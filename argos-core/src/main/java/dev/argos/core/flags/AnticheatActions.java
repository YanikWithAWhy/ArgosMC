package dev.argos.core.flags;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.argos.core.staff.Permission;
import dev.argos.core.staff.StaffAlerts;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Actions the own checks of an Agent took. A suggested security ban goes to the staff who may issue one; Argos never
 * bans by itself. Setbacks and kicks are only stored.
 */
@Component
public class AnticheatActions {

    static final String SUGGEST_SECURITY_BAN = "suggest-security-ban";
    private static final int MAX_TEXT_LENGTH = 64;

    private final StaffAlerts alerts;

    AnticheatActions(StaffAlerts alerts) {
        this.alerts = alerts;
    }

    public void record(String playerName, String server, JsonObject data) {
        if (data == null || !SUGGEST_SECURITY_BAN.equals(text(data, "action"))) {
            return;
        }
        String check = text(data, "check");
        String level = text(data, "level");
        alerts.send(Permission.PUNISH_SECURITY_BAN, "alert.suggest-security-ban",
                List.of(playerName, check == null ? "?" : check, level == null ? "?" : level, server), playerName);
    }

    private static String text(JsonObject data, String key) {
        JsonElement value = data.get(key);
        if (value == null || !value.isJsonPrimitive()) {
            return null;
        }
        String text = value.getAsString().strip();
        return text.length() > MAX_TEXT_LENGTH ? text.substring(0, MAX_TEXT_LENGTH) : text;
    }
}
