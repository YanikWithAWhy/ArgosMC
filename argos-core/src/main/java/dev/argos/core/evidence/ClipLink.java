package dev.argos.core.evidence;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A link to a clip on a site staff use for recordings. Only these sites are taken, and the stored link is built
 * from the clip's ID alone, never copied from what was pasted, so it cannot point anywhere else or carry anything.
 *
 * @param videoId {@code null} for Medal, which the Console shows as a link only
 */
public record ClipLink(String provider, String videoId, String url) {

    private static final Pattern YOUTUBE_ID = Pattern.compile("[A-Za-z0-9_-]{11}");
    private static final Pattern STREAMABLE_ID = Pattern.compile("[a-z0-9]{3,16}");
    private static final Pattern TWITCH_SLUG = Pattern.compile("[A-Za-z0-9_-]{3,100}");
    private static final Pattern TWITCH_CLIP_PATH = Pattern.compile("/[A-Za-z0-9_]{1,40}/clip/([A-Za-z0-9_-]{3,100})");
    private static final Pattern MEDAL_PATH = Pattern.compile("/(?:[A-Za-z0-9_-]{1,100}/){0,6}[A-Za-z0-9_-]{1,100}");

    public static Optional<ClipLink> parse(String pasted) {
        if (pasted == null || pasted.isBlank() || pasted.length() > 500) {
            return Optional.empty();
        }
        URI uri;
        try {
            uri = new URI(pasted.strip());
        } catch (URISyntaxException e) {
            return Optional.empty();
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        String path = uri.getPath() == null ? "" : uri.getPath();
        if (!scheme.equals("https") && !scheme.equals("http") || uri.getUserInfo() != null || uri.getPort() != -1) {
            return Optional.empty();
        }
        switch (host) {
            case "youtube.com", "www.youtube.com", "m.youtube.com" -> {
                String id = path.equals("/watch") ? query(uri, "v")
                        : path.startsWith("/shorts/") ? path.substring("/shorts/".length())
                        : path.startsWith("/live/") ? path.substring("/live/".length()) : null;
                return youtube(id);
            }
            case "youtu.be" -> {
                return youtube(path.length() > 1 ? path.substring(1) : null);
            }
            case "streamable.com", "www.streamable.com" -> {
                String id = path.length() > 1 ? path.substring(1) : "";
                return STREAMABLE_ID.matcher(id).matches()
                        ? Optional.of(new ClipLink("streamable", id, "https://streamable.com/" + id)) : Optional.empty();
            }
            case "clips.twitch.tv" -> {
                String slug = path.length() > 1 ? path.substring(1) : "";
                return twitch(slug);
            }
            case "twitch.tv", "www.twitch.tv", "m.twitch.tv" -> {
                Matcher matcher = TWITCH_CLIP_PATH.matcher(path);
                return matcher.matches() ? twitch(matcher.group(1)) : Optional.empty();
            }
            case "medal.tv", "www.medal.tv" -> {
                return MEDAL_PATH.matcher(path).matches()
                        ? Optional.of(new ClipLink("medal", null, "https://medal.tv" + path)) : Optional.empty();
            }
            default -> {
                return Optional.empty();
            }
        }
    }

    private static Optional<ClipLink> youtube(String id) {
        return id != null && YOUTUBE_ID.matcher(id).matches()
                ? Optional.of(new ClipLink("youtube", id, "https://www.youtube.com/watch?v=" + id)) : Optional.empty();
    }

    private static Optional<ClipLink> twitch(String slug) {
        return TWITCH_SLUG.matcher(slug).matches()
                ? Optional.of(new ClipLink("twitch", slug, "https://clips.twitch.tv/" + slug)) : Optional.empty();
    }

    private static String query(URI uri, String name) {
        String query = uri.getRawQuery();
        if (query == null) {
            return null;
        }
        for (String part : query.split("&")) {
            int equals = part.indexOf('=');
            if (equals > 0 && part.substring(0, equals).equals(name)) {
                return part.substring(equals + 1);
            }
        }
        return null;
    }
}
