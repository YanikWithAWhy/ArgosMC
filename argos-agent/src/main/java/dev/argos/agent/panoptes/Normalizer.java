package dev.argos.agent.panoptes;

import java.text.Normalizer.Form;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Brings text to one comparable form, so the usual ways around a word list fall through: capitals, accents,
 * digits for letters ({@code b1tch}), look-alike letters from other alphabets ({@code bіtch} with a Cyrillic i)
 * and letters set apart ({@code b i t c h}, {@code f.u.c.k}). Stretched letters ({@code fuuuuck}) are handled by
 * {@link #collapse}.
 */
final class Normalizer {

    private static final Map<Character, Character> SUBSTITUTES = Map.ofEntries(
            Map.entry('0', 'o'), Map.entry('1', 'i'), Map.entry('3', 'e'), Map.entry('4', 'a'), Map.entry('5', 's'),
            Map.entry('7', 't'), Map.entry('8', 'b'), Map.entry('@', 'a'), Map.entry('$', 's'), Map.entry('!', 'i'),
            Map.entry('|', 'l'),
            // Cyrillic and Greek letters that look like Latin ones
            Map.entry('а', 'a'), Map.entry('в', 'b'), Map.entry('е', 'e'), Map.entry('ё', 'e'), Map.entry('к', 'k'),
            Map.entry('м', 'm'), Map.entry('н', 'h'), Map.entry('о', 'o'), Map.entry('р', 'p'), Map.entry('с', 'c'),
            Map.entry('т', 't'), Map.entry('у', 'y'), Map.entry('х', 'x'), Map.entry('і', 'i'), Map.entry('ј', 'j'),
            Map.entry('ѕ', 's'), Map.entry('ο', 'o'), Map.entry('α', 'a'), Map.entry('ε', 'e'), Map.entry('ι', 'i'),
            Map.entry('κ', 'k'), Map.entry('ν', 'v'), Map.entry('ρ', 'p'), Map.entry('τ', 't'), Map.entry('υ', 'u'),
            Map.entry('χ', 'x'));
    private static final String SEPARATORS = "[^\\p{L}\\p{N}]+";

    private Normalizer() {
    }

    /**
     * The words of the text in comparable form. Single letters standing next to each other are joined, so a word
     * spelt out letter by letter is one word again.
     */
    static List<String> words(String text) {
        List<String> words = new ArrayList<>();
        StringBuilder letters = new StringBuilder();
        for (String word : fold(text).split(SEPARATORS)) {
            if (word.length() == 1) {
                letters.append(word);
                continue;
            }
            if (!letters.isEmpty()) {
                words.add(letters.toString());
                letters.setLength(0);
            }
            if (!word.isEmpty()) {
                words.add(word);
            }
        }
        if (!letters.isEmpty()) {
            words.add(letters.toString());
        }
        return words;
    }

    /**
     * Runs of single letters, such as {@code a b i t c h} in "what a b i t c h": a word spelt out may share its run
     * with a word of one letter before it, so the run is searched rather than compared whole.
     */
    static List<String> spelled(String text) {
        List<String> runs = new ArrayList<>();
        StringBuilder letters = new StringBuilder();
        for (String word : fold(text).split(SEPARATORS)) {
            if (word.length() == 1) {
                letters.append(word);
                continue;
            }
            if (letters.length() > 2) {
                runs.add(letters.toString());
            }
            letters.setLength(0);
        }
        if (letters.length() > 2) {
            runs.add(letters.toString());
        }
        return runs;
    }

    /** One entry of a word list in comparable form; a phrase keeps single spaces between its words. */
    static String entry(String entry) {
        return String.join(" ", fold(entry).strip().split(SEPARATORS)).strip();
    }

    /** Lower case, without accents, with look-alikes and digits replaced by the letters they stand for. */
    static String fold(String text) {
        String plain = java.text.Normalizer.normalize(text.toLowerCase(Locale.ROOT), Form.NFKD)
                .replaceAll("\\p{M}+", "")
                .replace("ß", "ss");
        StringBuilder folded = new StringBuilder(plain.length());
        for (int i = 0; i < plain.length(); i++) {
            char c = plain.charAt(i);
            // A sign stands for a letter only in front of one: "b!tch", but not "now!".
            boolean sign = !Character.isLetterOrDigit(c);
            boolean beforeLetter = i + 1 < plain.length() && Character.isLetterOrDigit(plain.charAt(i + 1));
            folded.append(sign && !beforeLetter ? c : SUBSTITUTES.getOrDefault(c, c));
        }
        return folded.toString();
    }

    /** Every run of the same letter cut down to one: {@code fuuuuck} and {@code fuck} both become {@code fuck}. */
    static String collapse(String word) {
        StringBuilder collapsed = new StringBuilder(word.length());
        for (int i = 0; i < word.length(); i++) {
            if (i == 0 || word.charAt(i) != word.charAt(i - 1)) {
                collapsed.append(word.charAt(i));
            }
        }
        return collapsed.toString();
    }
}
