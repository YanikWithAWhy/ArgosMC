package dev.argos.core.cases;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.argos.core.connections.RequestException;
import dev.argos.protocol.rpc.ErrorCodes;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.random.RandomGenerator;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * When ban waves run: on chosen days, at a random minute within a window, so nobody can wait for them. Stored in
 * {@code core_settings} with the time the next wave was rolled for, so a restart does not roll again.
 */
@Component
public class BanWaveSettings {

    static final String KEY = "ban_waves";

    /**
     * @param zone where the window's times are read, e.g. Europe/Berlin
     * @param nextAt the next wave, rolled within the window; {@code null} while waves are off
     */
    public record Settings(boolean enabled, Set<DayOfWeek> days, LocalTime from, LocalTime to, ZoneId zone,
            Instant nextAt) {

        public Settings {
            days = days.isEmpty() ? EnumSet.noneOf(DayOfWeek.class) : EnumSet.copyOf(days);
        }

        /** How a new network starts: off, Tuesdays and Fridays between 18:00 and 23:00. */
        static Settings defaults() {
            return new Settings(false, EnumSet.of(DayOfWeek.TUESDAY, DayOfWeek.FRIDAY), LocalTime.of(18, 0),
                    LocalTime.of(23, 0), ZoneId.of("UTC"), null);
        }

        Settings withNext(Instant next) {
            return new Settings(enabled, days, from, to, zone, next);
        }

        JsonObject toJson() {
            JsonObject json = new JsonObject();
            json.addProperty("enabled", enabled);
            JsonArray dayNames = new JsonArray();
            days.forEach(day -> dayNames.add(day.name()));
            json.add("days", dayNames);
            json.addProperty("from", from.toString());
            json.addProperty("to", to.toString());
            json.addProperty("zone", zone.getId());
            if (nextAt != null) {
                json.addProperty("nextAt", nextAt.toString());
            }
            return json;
        }
    }

    private final JdbcClient jdbc;

    BanWaveSettings(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** The stored settings; what a stored value leaves out comes from the defaults. */
    public Settings current() {
        return jdbc.sql("SELECT value::text FROM core_settings WHERE key = ?").param(KEY).query(String.class)
                .optional()
                .map(text -> read(JsonParser.parseString(text).getAsJsonObject()))
                .orElseGet(Settings::defaults);
    }

    void save(Settings settings, UUID actor) {
        jdbc.sql("""
                INSERT INTO core_settings (key, value, updated_by, updated_at) VALUES (?, ?::jsonb, ?, now())
                ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value, updated_by = EXCLUDED.updated_by,
                    updated_at = now()
                """)
                .params(KEY, settings.toJson().toString(), actor)
                .update();
    }

    /** The next wave if waves are on. */
    public Optional<Instant> next() {
        Settings settings = current();
        return settings.enabled() ? Optional.ofNullable(settings.nextAt()) : Optional.empty();
    }

    /**
     * Settings from what a Manager sent, checked strictly: the days by name, the window as HH:mm with its end after its
     * start, and a known time zone.
     */
    static Settings parse(boolean enabled, List<String> days, String from, String to, String zone) {
        Set<DayOfWeek> chosen = EnumSet.noneOf(DayOfWeek.class);
        for (String day : days == null ? List.<String>of() : days) {
            try {
                chosen.add(DayOfWeek.valueOf(day.strip().toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException | NullPointerException e) {
                throw new RequestException(ErrorCodes.INVALID_REQUEST, "'" + day + "' is not a day of the week");
            }
        }
        if (chosen.isEmpty()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Choose at least one day for ban waves");
        }
        LocalTime start = time(from);
        LocalTime end = time(to);
        if (!end.isAfter(start)) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "The window has to end after it starts, "
                    + "on the same day");
        }
        ZoneId zoneId;
        try {
            zoneId = ZoneId.of(zone == null || zone.isBlank() ? "UTC" : zone.strip());
        } catch (DateTimeException e) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "'" + zone + "' is not a time zone");
        }
        return new Settings(enabled, chosen, start, end, zoneId, null);
    }

    /**
     * The next wave after the given moment: on the first chosen day whose window is not over yet, at a random minute
     * of the window, or of what is left of it today.
     */
    static Optional<Instant> nextWave(Settings settings, Instant after, RandomGenerator random) {
        if (settings.days().isEmpty()) {
            return Optional.empty();
        }
        LocalDate day = after.atZone(settings.zone()).toLocalDate();
        for (int offset = 0; offset <= 7; offset++) {
            LocalDate date = day.plusDays(offset);
            if (!settings.days().contains(date.getDayOfWeek())) {
                continue;
            }
            ZonedDateTime start = date.atTime(settings.from()).atZone(settings.zone());
            ZonedDateTime end = date.atTime(settings.to()).atZone(settings.zone());
            Instant earliest = start.toInstant().isAfter(after) ? start.toInstant()
                    : after.plus(1, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.MINUTES);
            if (!earliest.isBefore(end.toInstant())) {
                continue;
            }
            long minutes = ChronoUnit.MINUTES.between(earliest, end.toInstant());
            return Optional.of(earliest.plus(minutes <= 0 ? 0 : random.nextLong(minutes), ChronoUnit.MINUTES));
        }
        return Optional.empty();
    }

    private static LocalTime time(String text) {
        try {
            return LocalTime.parse(text == null ? "" : text.strip()).truncatedTo(ChronoUnit.MINUTES);
        } catch (DateTimeParseException e) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "'" + text + "' is not a time like 18:00");
        }
    }

    private static Settings read(JsonObject json) {
        Settings defaults = Settings.defaults();
        Set<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
        if (json.has("days") && json.get("days").isJsonArray()) {
            json.getAsJsonArray("days").forEach(day -> {
                try {
                    days.add(DayOfWeek.valueOf(day.getAsString()));
                } catch (IllegalArgumentException ignored) {
                    // A day this version does not know is left out.
                }
            });
        } else {
            days.addAll(defaults.days());
        }
        return new Settings(json.has("enabled") && json.get("enabled").getAsBoolean(), days,
                json.has("from") ? LocalTime.parse(json.get("from").getAsString()) : defaults.from(),
                json.has("to") ? LocalTime.parse(json.get("to").getAsString()) : defaults.to(),
                json.has("zone") ? ZoneId.of(json.get("zone").getAsString()) : defaults.zone(),
                json.has("nextAt") ? Instant.parse(json.get("nextAt").getAsString()) : null);
    }
}
