package dev.argos.core.evidence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Clip links: the known sites only, stored as links the Core builds from the clip's ID. */
class ClipLinkTest {

    @Test
    void knownSitesBecomeCleanLinks() {
        check("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=42s", "youtube", "dQw4w9WgXcQ",
                "https://www.youtube.com/watch?v=dQw4w9WgXcQ");
        check("https://youtu.be/dQw4w9WgXcQ?si=tracking", "youtube", "dQw4w9WgXcQ",
                "https://www.youtube.com/watch?v=dQw4w9WgXcQ");
        check("https://youtube.com/shorts/dQw4w9WgXcQ", "youtube", "dQw4w9WgXcQ",
                "https://www.youtube.com/watch?v=dQw4w9WgXcQ");
        check("https://streamable.com/abc123", "streamable", "abc123", "https://streamable.com/abc123");
        check("https://clips.twitch.tv/FunnyClipSlug-AbC_123", "twitch", "FunnyClipSlug-AbC_123",
                "https://clips.twitch.tv/FunnyClipSlug-AbC_123");
        check("https://www.twitch.tv/somestreamer/clip/FunnyClipSlug-AbC_123?filter=clips", "twitch",
                "FunnyClipSlug-AbC_123", "https://clips.twitch.tv/FunnyClipSlug-AbC_123");
        check("https://medal.tv/games/minecraft/clips/abcDEF123/xyz", "medal", null,
                "https://medal.tv/games/minecraft/clips/abcDEF123/xyz");
    }

    @Test
    void everythingElseIsRefused() {
        for (String link : new String[] {
                "javascript:alert(1)",
                "data:text/html,<script>alert(1)</script>",
                "https://youtube.com.evil.example/watch?v=dQw4w9WgXcQ",
                "https://evil.example/youtube.com/watch?v=dQw4w9WgXcQ",
                "https://www.youtube.com@evil.example/watch?v=dQw4w9WgXcQ",
                "https://www.youtube.com:8443/watch?v=dQw4w9WgXcQ",
                "https://www.youtube.com/watch?v=dQw4w9WgXcQ\"><script>",
                "https://www.youtube.com/watch?v=short",
                "ftp://streamable.com/abc123",
                "https://streamable.com/../../etc/passwd",
                "https://medal.tv/clips/<script>",
                "",
                "   "}) {
            assertTrue(ClipLink.parse(link).isEmpty(), link);
        }
    }

    private static void check(String pasted, String provider, String id, String url) {
        ClipLink link = ClipLink.parse(pasted).orElseThrow(() -> new AssertionError(pasted));
        assertEquals(provider, link.provider());
        assertEquals(id, link.videoId());
        assertEquals(url, link.url());
    }
}
