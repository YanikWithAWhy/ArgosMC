package dev.argos.core.evidence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/** Uploaded pictures come back as new files holding only their pixels; anything else is refused. */
class ImageSanitizerTest {

    @Test
    void aPngLosesItsTextChunksAndWhateverFollowsIt() throws Exception {
        byte[] png = png(200, 120);
        byte[] dirty = concat(insertAfterHeader(png, chunk("tEXt", "Comment\0<script>alert(1)</script>")),
                "<html><script>alert(2)</script>".getBytes(StandardCharsets.US_ASCII));

        ImageSanitizer.Sanitized clean = ImageSanitizer.sanitize(dirty);

        assertEquals("image/png", clean.mime());
        assertEquals(200, clean.width());
        assertEquals(120, clean.height());
        String text = new String(clean.content(), StandardCharsets.ISO_8859_1);
        assertFalse(text.contains("script"), "nothing of the hidden text survives");
        BufferedImage read = ImageIO.read(new ByteArrayInputStream(clean.content()));
        assertEquals(new Color(10, 120, 200).getRGB(), read.getRGB(5, 5), "the pixels stay");
    }

    @Test
    void aJpegLosesItsExifData() throws Exception {
        byte[] jpeg = jpeg(320, 240);
        byte[] app1 = concat(new byte[] {(byte) 0xFF, (byte) 0xE1, 0, 30},
                "Exif\0\0GPS 52.5200N 13.4050E".getBytes(StandardCharsets.US_ASCII));
        byte[] withExif = concat(new byte[] {(byte) 0xFF, (byte) 0xD8}, concat(app1,
                java.util.Arrays.copyOfRange(jpeg, 2, jpeg.length)));

        ImageSanitizer.Sanitized clean = ImageSanitizer.sanitize(withExif);

        assertEquals("image/jpeg", clean.mime());
        String text = new String(clean.content(), StandardCharsets.ISO_8859_1);
        assertFalse(text.contains("52.5200N"), "where the photo was taken is gone");
        assertFalse(text.contains("Exif"));
    }

    @Test
    void otherFilesAreRefusedWhateverTheyCallThemselves() {
        for (String disguised : new String[] {"<html><script>alert(1)</script></html>",
                "<svg xmlns=\"http://www.w3.org/2000/svg\" onload=\"alert(1)\"/>", "%PDF-1.7", "RIFF....WEBPVP8 "}) {
            assertThrows(ImageSanitizer.Refused.class,
                    () -> ImageSanitizer.sanitize(disguised.getBytes(StandardCharsets.US_ASCII)), disguised);
        }
        assertThrows(ImageSanitizer.Refused.class, () -> ImageSanitizer.sanitize(new byte[0]));
    }

    @Test
    void aSmallFileClaimingToBeHugeIsRefusedBeforeDecoding() throws Exception {
        byte[] png = png(10, 10);
        // Rewrite the header to claim 100,000 × 100,000 pixels.
        ByteBuffer header = ByteBuffer.allocate(13).putInt(100_000).putInt(100_000);
        header.put(8, (byte) 8).put(9, (byte) 6);
        byte[] huge = concat(java.util.Arrays.copyOfRange(png, 0, 8), concat(chunk("IHDR", header.array()),
                java.util.Arrays.copyOfRange(png, 33, png.length)));

        ImageSanitizer.Refused refused = assertThrows(ImageSanitizer.Refused.class, () -> ImageSanitizer.sanitize(huge));
        assertTrue(refused.getMessage().contains("limited"), refused.getMessage());
    }

    @Test
    void aBrokenPictureIsRefused() throws Exception {
        byte[] png = png(50, 50);
        byte[] broken = java.util.Arrays.copyOf(png, 60);
        assertThrows(ImageSanitizer.Refused.class, () -> ImageSanitizer.sanitize(broken));
    }

    private static byte[] png(int width, int height) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image(width, height, BufferedImage.TYPE_INT_ARGB), "png", out);
        return out.toByteArray();
    }

    private static byte[] jpeg(int width, int height) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image(width, height, BufferedImage.TYPE_INT_RGB), "jpeg", out);
        return out.toByteArray();
    }

    private static BufferedImage image(int width, int height, int type) {
        BufferedImage image = new BufferedImage(width, height, type);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(new Color(10, 120, 200));
        graphics.fillRect(0, 0, width, height);
        graphics.dispose();
        return image;
    }

    private static byte[] chunk(String type, String data) {
        return chunk(type, data.getBytes(StandardCharsets.ISO_8859_1));
    }

    private static byte[] chunk(String type, byte[] data) {
        byte[] typeBytes = type.getBytes(StandardCharsets.US_ASCII);
        CRC32 crc = new CRC32();
        crc.update(typeBytes);
        crc.update(data);
        return ByteBuffer.allocate(12 + data.length).putInt(data.length).put(typeBytes).put(data)
                .putInt((int) crc.getValue()).array();
    }

    /** After the 8-byte signature and the 25-byte IHDR chunk. */
    private static byte[] insertAfterHeader(byte[] png, byte[] chunk) {
        return concat(java.util.Arrays.copyOfRange(png, 0, 33), concat(chunk,
                java.util.Arrays.copyOfRange(png, 33, png.length)));
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] result = java.util.Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, result, a.length, b.length);
        return result;
    }
}
