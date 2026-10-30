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

    @TempDir
    Path directory;

    @Test
    void fillsArgumentsAndTranslatesColourCodes() {
        Messages messages = Messages.load(directory, new PunishmentCacheTest.SilentLogger());

        assertEquals("§8[§3Argos§8] §aKicked §fSteve§a.", messages.get("command.kicked", "Steve"));
    }

    @Test
    void colourCodesInArgumentsStayAsTyped() {
        Messages messages = Messages.load(directory, new PunishmentCacheTest.SilentLogger());

        assertEquals("§8[§3Argos§8] §aKicked §f&kSteve§a.", messages.get("command.kicked", "&kSteve"));
    }

    @Test
    void aPrefixOfTheServersOwnShowsAsWritten() throws Exception {
        Files.writeString(directory.resolve(Messages.FILE_NAME), "prefix=&6[Steve's {Server}]\n");

        Messages messages = Messages.load(directory, new PunishmentCacheTest.SilentLogger());

        assertEquals("§6[Steve's {Server}] §aKicked §fAlex§a.", messages.get("command.kicked", "Alex"));
        assertEquals("§6[Steve's {Server}] §cYou cannot report yourself.", messages.get("report.self"));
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
    void banScreenPointsToTheCoresAppealPageUnlessTheServerNamesItsOwn() {
        Messages messages = Messages.load(directory, new PunishmentCacheTest.SilentLogger());
        Messages own = messages.withAppeal("discord.gg/example");
        var ban = PunishmentCacheTest.ban(5, PunishmentType.BAN, UUID.randomUUID(), null, null);
        messages.useAppealPage("https://argos.example.net/appeal");
        own.useAppealPage("https://argos.example.net/appeal");

        assertTrue(messages.denial(ban).contains("https://argos.example.net/appeal"), messages.denial(ban));
        assertTrue(messages.appealsOn());
        assertTrue(own.denial(ban).contains("discord.gg/example") && !own.denial(ban).contains("argos.example.net"));
        messages.useAppealPage(null);
        assertTrue(!messages.denial(ban).contains("Appeal"), "appeals switched off again");
    }

    @Test
    void unknownErrorFallsBackToTheCoresText() {
        Messages messages = Messages.load(directory, new PunishmentCacheTest.SilentLogger());

        String text = messages.error(new CompletionException(new CoreRequestException(ErrorCodes.NO_PERMISSION, "Nope")));

        assertEquals("§8[§3Argos§8] §cNope", text);
    }

    @Test
    void durationsUseTheTwoLargestUnits() {
        assertEquals("29d 23h", TimeFormat.duration(Duration.ofDays(30).minusHours(1)));
        assertEquals("5h 12m", TimeFormat.duration(Duration.ofMinutes(312)));
        assertEquals("<1m", TimeFormat.duration(Duration.ofSeconds(20)));
    }
}
