package dev.argos.common;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class GradientTest {

    @Test
    void everyLetterTakesOneStep() {
        assertEquals("§x§0§0§0§0§0§0a§x§8§0§8§0§8§0b§x§f§f§f§f§f§fc§r",
                Gradient.apply("<gradient:#000000:#FFFFFF>abc</gradient>"));
    }

    /** The colours MiniMessage gives the same text. */
    @Test
    void runsThroughEveryColour() {
        assertEquals("§x§4§f§8§6§f§fA§x§3§4§a§d§e§2r§x§1§9§d§3§c§5g§x§7§7§e§0§9§8o§x§d§4§e§c§6§as§r",
                Gradient.apply("<gradient:#4F86FF:#19D3C5:#D4EC6A>Argos</gradient>"));
    }

    @Test
    void codesInsideCountUntilReset() {
        assertEquals("§x§0§0§0§0§0§0a§x§5§5§5§5§5§5§lb§x§a§a§a§a§a§a§l§oc§x§f§f§f§f§f§fd§r",
                Gradient.apply("<gradient:#000000:#FFFFFF>a&lb&oc&rd</gradient>"));
    }

    @Test
    void whatStandsAroundItStays() {
        assertEquals("&8[§x§f§f§0§0§0§0A§r&8]", Gradient.apply("&8[<gradient:#FF0000:#00FF00>A</gradient>&8]"));
    }

    @Test
    void aLetterOfTwoCharactersStaysWhole() {
        assertEquals("§x§0§0§0§0§0§0😀§x§f§f§f§f§f§f!§r", Gradient.apply("<gradient:#000000:#FFFFFF>😀!</gradient>"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"&8[&3Argos&8]", "<gradient:#FF0000>one colour</gradient>", "<gradient:red:blue>names</gradient>",
            "<gradient:#FF0000:#00FF00>no end", "<gradient:#FF00:#00FF00>too short</gradient>"})
    void anythingElseStaysAsWritten(String text) {
        assertEquals(text, Gradient.apply(text));
    }
}
