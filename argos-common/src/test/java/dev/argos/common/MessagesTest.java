package dev.argos.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.argos.protocol.PunishmentType;
import dev.argos.protocol.rpc.ErrorCodes;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MessagesTest {

    /** The name in bold, the whole from grey to white. */
    private static final String PREFIX = "§x§8§c§8§c§8§c[§x§9§f§9§f§9§f§lA§x§b§2§b§2§b§2§lr§x§c§6§c§6§c§6§lg"
            + "§x§d§9§d§9§d§9§lo§x§e§c§e§c§e§c§ls§x§f§f§f§f§f§f]§r";

    @TempDir
    Path directory;

    @Test
    void fillsArgumentsAndTranslatesColourCodes() {
        Messages messages = Messages.load(directory, new PunishmentCacheTest.SilentLogger());

        assertEquals(PREFIX + " §aKicked §fSteve§a.", messages.get("command.kicked", "Steve"));
    }

    @Test
    void colourCodesInArgumentsStayAsTyped() {
        Messages messages = Messages.load(directory, new PunishmentCacheTest.SilentLogger());

        assertEquals(PREFIX + " §aKicked §f&kSteve§a.", messages.get("command.kicked", "&kSteve"));
    }

    @Test
    void aPrefixOfTheServersOwnShowsAsWritten() throws Exception {
        Files.writeString(directory.resolve(Messages.FILE_NAME), "prefix=&6[Steve's {Server}]\n");

        Messages messages = Messages.load(directory, new PunishmentCacheTest.SilentLogger());

        assertEquals("§6[Steve's {Server}] §aKicked §fAlex§a.", messages.get("command.kicked", "Alex"));
        assertEquals("§6[Steve's {Server}] §cYou cannot report yourself.", messages.get("report.self"));
    }

    @Test
    void aGradientOfTheServersOwnMayContainAnything() throws Exception {
        Files.writeString(directory.resolve(Messages.FILE_NAME),
                "prefix=<gradient:#4F86FF:#19D3C5:#D4EC6A>Steve's {Server} & $1</gradient>\n");

        Messages messages = Messages.load(directory, new PunishmentCacheTest.SilentLogger());

        assertEquals("Steve's {Server} & $1 Kicked Alex.", messages.get("command.kicked", "Alex").replaceAll("§.", ""));
        assertEquals("Steve's {Server} & $1 You cannot report yourself.",
                messages.get("report.self").replaceAll("§.", ""));
    }

    @Test
    void fileInTheDataFolderOverridesSingleKeys() throws Exception {
        Files.writeString(directory.resolve(Messages.FILE_NAME), "command.kicked=&a{0} wurde gekickt.\n");

        Messages messages = Messages.load(directory, new PunishmentCacheTest.SilentLogger());

        assertEquals("§aSteve wurde gekickt.", messages.get("command.kicked", "Steve"));
        assertTrue(messages.get("command.players-only").contains("Only players"));
    }

    @Test
    void securityBanMessageNamesTheCase() {
        Messages messages = Messages.load(directory, new PunishmentCacheTest.SilentLogger());

        String denial = messages.denial(PunishmentCacheTest.ban(9, PunishmentType.SECURITY_BAN, UUID.randomUUID(), null, null));

        assertTrue(denial.contains("case #3"), denial);
    }

    @Test
    void banScreenNamesWhereToAppealOnlyWhenSet() {
        Messages messages = Messages.load(directory, new PunishmentCacheTest.SilentLogger());
        var ban = PunishmentCacheTest.ban(4, PunishmentType.BAN, UUID.randomUUID(), null, null);

        assertTrue(messages.denial(ban).contains("BANNED"), messages.denial(ban));
        assertTrue(!messages.denial(ban).contains("Appeal"), messages.denial(ban));
        assertTrue(messages.withAppeal("discord.gg/example").denial(ban).contains("discord.gg/example"));
        assertTrue(!messages.withAppeal(" ").denial(ban).contains("Appeal"));
    }

    @Test
    void theCoresAppealPageCountsUnlessTheServerNamesItsOwn() {
        Messages messages = Messages.load(directory, new PunishmentCacheTest.SilentLogger());
        Messages own = messages.withAppeal("discord.gg/example");
        var ban = PunishmentCacheTest.ban(5, PunishmentType.BAN, UUID.randomUUID(), null, null);
        messages.useAppealPage("https://argos.example.net/appeal");
        own.useAppealPage("https://argos.example.net/appeal");

        assertEquals("https://argos.example.net/appeal", messages.appealPage(ban).orElseThrow());
        assertTrue(messages.appealPage(PunishmentCacheTest.ban(6, PunishmentType.SECURITY_BAN, UUID.randomUUID(), null,
                null)).isEmpty(), "a review needs no appeal");
        assertTrue(messages.appealsOn());
        assertTrue(own.appealPage(ban).isEmpty() && own.denial(ban).contains("discord.gg/example"));
        messages.useAppealPage(null);
        assertTrue(messages.appealPage(ban).isEmpty(), "appeals switched off again");
    }

    @Test
    void unknownErrorFallsBackToTheCoresText() {
        Messages messages = Messages.load(directory, new PunishmentCacheTest.SilentLogger());

        String text = messages.error(new CompletionException(new CoreRequestException(ErrorCodes.NO_PERMISSION, "Nope")));

        assertEquals(PREFIX + " §cNope", text);
    }

    @Test
    void durationsUseTheTwoLargestUnits() {
        assertEquals("29d 23h", TimeFormat.duration(Duration.ofDays(30).minusHours(1)));
        assertEquals("5h 12m", TimeFormat.duration(Duration.ofMinutes(312)));
        assertEquals("<1m", TimeFormat.duration(Duration.ofSeconds(20)));
    }
}
