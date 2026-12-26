package dev.argos.common;

import dev.argos.protocol.PunishmentType;
import dev.argos.protocol.rpc.PunishmentInfo;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.CompletionException;
import java.util.regex.Pattern;

/**
 * Texts shown in the game. English by default; a {@code messages.properties} in the plugin folder overrides
 * single keys, which is how translations will plug in. {@code &} starts a colour code.
 */
public final class Messages {

    public static final String FILE_NAME = "messages.properties";
    private static final String DEFAULTS = "/argos-messages.properties";
    /** Stands for the prefix in messages, so every line in the chat can be told apart as one of Argos. */
    static final String PREFIX_TOKEN = "%prefix%";
    static final Pattern COLOR_CODE = Pattern.compile("&([0-9a-fk-orA-FK-OR])");

    private final Properties texts;
    private final String prefix;
    private final String appeal;
    /** The Core's appeal page, used when the server's config names no place to appeal. */
    private volatile String appealPage;

    private Messages(Properties texts, String appeal) {
        this.texts = texts;
        this.prefix = Gradient.apply(texts.getProperty("prefix"));
        this.appeal = appeal;
    }

    /** @param appeal where banned players can appeal, e.g. a Discord link; blank for no such line */
    public Messages withAppeal(String appeal) {
        return new Messages(texts, appeal == null || appeal.isBlank() ? null : appeal.strip());
    }

    /** @param url the Core's appeal page from the Welcome, {@code null} while the Core has appeals off */
    public void useAppealPage(String url) {
        appealPage = url == null || url.isBlank() ? null : url.strip();
    }

    /** Whether the Core takes appeals, as far as the last Welcome said. */
    public boolean appealsOn() {
        return appealPage != null;
    }

    public static Messages load(Path dataDirectory, ArgosLogger logger) {
        Properties texts = new Properties();
        try (InputStream defaults = Messages.class.getResourceAsStream(DEFAULTS)) {
            if (defaults == null) {
                throw new IllegalStateException(DEFAULTS + " is missing from the plugin jar");
            }
            texts.load(new InputStreamReader(defaults, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("Could not read " + DEFAULTS, e);
        }
        Path overrides = dataDirectory == null ? null : dataDirectory.resolve(FILE_NAME);
        if (overrides != null && Files.exists(overrides)) {
            Properties custom = new Properties();
            try (Reader reader = Files.newBufferedReader(overrides, StandardCharsets.UTF_8)) {
                custom.load(reader);
                texts.putAll(custom);
            } catch (IOException e) {
                logger.warn("Ignoring " + overrides + ": " + e.getMessage());
            }
        }
        return new Messages(texts, null);
    }

    /**
     * Pass strings, not numbers, as arguments; numbers would be formatted with grouping separators. Colour codes
     * count only in the message itself: an argument such as a player's text keeps its {@code &} as typed.
     */
    public String get(String key, Object... args) {
        String pattern = texts.getProperty(key);
        if (pattern == null) {
            return key;
        }
        if (pattern.contains(PREFIX_TOKEN)) {
            // MessageFormat reads apostrophes and braces; a prefix someone wrote shows as it is.
            String literal = args.length == 0 ? prefix : "'" + prefix.replace("'", "''") + "'";
            pattern = pattern.replace(PREFIX_TOKEN, literal);
        }
        String coloured = COLOR_CODE.matcher(pattern).replaceAll("§$1");
        return args.length == 0 ? coloured : new MessageFormat(coloured, Locale.ROOT).format(args);
    }

    public boolean has(String key) {
        return texts.containsKey(key);
    }

    /** The message for a failed request: a translation of the error code, else the Core's English text. */
    public String error(Throwable failure) {
        Throwable cause = failure instanceof CompletionException && failure.getCause() != null ? failure.getCause() : failure;
        if (cause instanceof CoreRequestException request) {
            String key = "error." + request.code();
            return has(key) ? get(key, request.getMessage()) : get("error.generic", request.getMessage());
        }
        return get("error.generic", String.valueOf(cause.getMessage()));
    }

    /**
     * The Core's appeal page, if this punishment can be appealed there: the Core takes appeals, and the server's
     * config names no other place.
     */
    public Optional<String> appealPage(PunishmentInfo punishment) {
        return punishment.type() == PunishmentType.SECURITY_BAN || appeal != null ? Optional.empty()
                : Optional.ofNullable(appealPage);
    }

    /**
     * What a player sees when a ban keeps them out. {@link LoginGuard} adds the way to the Core's appeal page, which
     * depends on who sees it.
     */
    public String denial(PunishmentInfo punishment) {
        if (punishment.type() == PunishmentType.SECURITY_BAN) {
            return get("login.security-ban", caseNumber(punishment), String.valueOf(punishment.id()));
        }
        String denial = get("login.banned", reasons(punishment), expiry(punishment), String.valueOf(punishment.id()));
        return appeal == null ? denial : denial + get("login.appeal", appeal);
    }

    public String reasons(PunishmentInfo punishment) {
        return punishment.reasons().isEmpty() ? "-" : String.join(", ", punishment.reasons());
    }

    /** {@code permanent}, or the date and how long is left. */
    public String expiry(PunishmentInfo punishment) {
        if (punishment.endsAt() == null) {
            return get(punishment.type() == PunishmentType.SECURITY_BAN ? "time.until-review" : "time.permanent");
        }
        long left = punishment.endsAt() - System.currentTimeMillis();
        return get("time.until", TimeFormat.dateTime(punishment.endsAt()), TimeFormat.duration(Duration.ofMillis(left)));
    }

    /** How long a punishment lasts in total, for confirmations. */
    public String length(PunishmentInfo punishment) {
        if (punishment.endsAt() == null) {
            return get(punishment.type() == PunishmentType.SECURITY_BAN ? "time.until-review" : "time.permanent");
        }
        return TimeFormat.duration(Duration.ofMillis(punishment.endsAt() - punishment.startsAt()));
    }

    private static String caseNumber(PunishmentInfo punishment) {
        return punishment.caseId() == null ? "-" : String.valueOf(punishment.caseId());
    }
}
