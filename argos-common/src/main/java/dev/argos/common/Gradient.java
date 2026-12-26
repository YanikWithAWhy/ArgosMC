package dev.argos.common;

import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * {@code <gradient:#8C8C8C:#FFFFFF>text</gradient>}, written as in MiniMessage: the text runs through two or more
 * colours, one step per letter. {@code &} codes inside count until {@code &r}, which goes back to the plain gradient.
 */
final class Gradient {

    private static final Pattern TAG = Pattern.compile("<gradient((?::#[0-9a-fA-F]{6}){2,})>(.*?)</gradient>");

    private Gradient() {
    }

    /** Puts {@code §} codes in place of every gradient. Anything written differently stays as it is. */
    static String apply(String text) {
        return TAG.matcher(text).replaceAll(tag -> Matcher.quoteReplacement(colour(tag.group(2), stops(tag.group(1)))));
    }

    private static int[] stops(String colours) {
        return Arrays.stream(colours.substring(2).split(":#")).mapToInt(hex -> Integer.parseInt(hex, 16)).toArray();
    }

    private static String colour(String text, int[] stops) {
        String letters = Messages.COLOR_CODE.matcher(text).replaceAll("");
        int steps = Math.max(1, letters.codePointCount(0, letters.length()) - 1);
        Matcher code = Messages.COLOR_CODE.matcher(text);
        StringBuilder result = new StringBuilder();
        String codes = "";
        int step = 0;
        int position = 0;
        while (position < text.length()) {
            if (code.region(position, text.length()).lookingAt()) {
                codes = code.group(1).equalsIgnoreCase("r") ? "" : codes + "§" + code.group(1);
                position = code.end();
                continue;
            }
            int letter = text.codePointAt(position);
            // The colour comes first: it would end formats such as bold.
            result.append(colourAt(stops, (double) step / steps)).append(codes).appendCodePoint(letter);
            step++;
            position += Character.charCount(letter);
        }
        // Without this, what follows would go on in the colour of the last letter.
        return result.append("§r").toString();
    }

    /**
     * @param along how far through the gradient, from 0 to 1
     * @return the notation that Spigot, Paper, BungeeCord and Velocity read, e.g. {@code §x§8§c§8§c§8§c}
     */
    private static String colourAt(int[] stops, double along) {
        double position = along * (stops.length - 1);
        int from = Math.min((int) position, stops.length - 2);
        int colour = 0;
        for (int shift = 16; shift >= 0; shift -= 8) {
            int start = stops[from] >> shift & 0xFF;
            int end = stops[from + 1] >> shift & 0xFF;
            colour |= (int) Math.round(start + (end - start) * (position - from)) << shift;
        }
        return "§x" + String.format("%06x", colour).replaceAll(".", "§$0");
    }
}
