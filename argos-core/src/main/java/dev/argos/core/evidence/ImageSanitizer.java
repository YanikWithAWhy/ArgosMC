package dev.argos.core.evidence;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.concurrent.Semaphore;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;

/**
 * Turns an uploaded picture into a new file that holds nothing but its pixels. Only PNG, JPEG and GIF are taken,
 * recognised by their first bytes rather than by name or type; the size is checked before anything is decoded, so
 * a tiny file claiming to be huge is refused; and the result is written from scratch, so metadata, comments,
 * trailing data or anything else hidden in the upload does not survive. A JPEG stays a JPEG, everything else
 * becomes a PNG; GIFs keep their first frame.
 */
public final class ImageSanitizer {

    public static final int MAX_BYTES = 10 * 1024 * 1024;
    static final int MAX_SIDE = 8192;
    static final long MAX_PIXELS = 12_000_000;
    /** Decoding needs memory; two at a time is plenty for a Console. */
    private static final Semaphore DECODING = new Semaphore(2);

    public record Sanitized(byte[] content, String mime, int width, int height) {
    }

    /** Why an upload was refused, in words for the uploader. */
    public static final class Refused extends Exception {
        Refused(String message) {
            super(message);
        }
    }

    private ImageSanitizer() {
    }

    public static Sanitized sanitize(byte[] upload) throws Refused {
        if (upload == null || upload.length == 0) {
            throw new Refused("Choose a picture");
        }
        if (upload.length > MAX_BYTES) {
            throw new Refused("Pictures are limited to " + MAX_BYTES / 1024 / 1024 + " MB");
        }
        String format = format(upload);
        try {
            DECODING.acquire();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Refused("The Core is shutting down");
        }
        try {
            BufferedImage decoded = decode(upload, format);
            boolean jpeg = format.equals("jpeg");
            BufferedImage clean = new BufferedImage(decoded.getWidth(), decoded.getHeight(),
                    jpeg ? BufferedImage.TYPE_INT_RGB : BufferedImage.TYPE_INT_ARGB);
            Graphics2D graphics = clean.createGraphics();
            try {
                graphics.drawImage(decoded, 0, 0, null);
            } finally {
                graphics.dispose();
            }
            byte[] content = jpeg ? writeJpeg(clean) : writePng(clean);
            return new Sanitized(content, jpeg ? "image/jpeg" : "image/png", clean.getWidth(), clean.getHeight());
        } catch (IOException | RuntimeException e) {
            throw new Refused("This picture could not be read; save it as PNG or JPEG and try again");
        } finally {
            DECODING.release();
        }
    }

    /** The format by the file's first bytes, whatever its name says. */
    static String format(byte[] data) throws Refused {
        if (starts(data, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)) {
            return "png";
        }
        if (starts(data, 0xFF, 0xD8, 0xFF)) {
            return "jpeg";
        }
        if (starts(data, 0x47, 0x49, 0x46, 0x38)) {
            return "gif";
        }
        throw new Refused("Only PNG, JPEG and GIF pictures can be added");
    }

    private static BufferedImage decode(byte[] upload, String format) throws IOException, Refused {
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(upload))) {
            Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName(format);
            if (!readers.hasNext() || input == null) {
                throw new Refused("This picture could not be read");
            }
            ImageReader reader = readers.next();
            try {
                // Metadata is never read: only the size and the first image's pixels.
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || width > MAX_SIDE || height > MAX_SIDE
                        || (long) width * height > MAX_PIXELS) {
                    throw new Refused("Pictures are limited to " + MAX_SIDE + " pixels per side and "
                            + MAX_PIXELS / 1_000_000 + " megapixels");
                }
                return reader.read(0);
            } finally {
                reader.dispose();
            }
        }
    }

    private static byte[] writePng(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (!ImageIO.write(image, "png", out)) {
            throw new IOException("No PNG writer");
        }
        return out.toByteArray();
    }

    private static byte[] writeJpeg(BufferedImage image) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ImageOutputStream output = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(output);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(0.9f);
            writer.write(null, new IIOImage(image, null, null), param);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }

    private static boolean starts(byte[] data, int... prefix) {
        if (data.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if ((data[i] & 0xFF) != prefix[i]) {
                return false;
            }
        }
        return true;
    }
}
