package dev.argos.core.console.auth;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * One-time codes for when the authenticator app is gone. Only keyed hashes are stored; the codes are shown once,
 * right after they are made.
 */
@Repository
public class BackupCodes {

    static final int COUNT = 10;
    /** No 0/O and 1/I, which are easy to mix up when copied by hand. */
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int GROUP = 5;

    private final JdbcClient jdbc;
    private final ConsoleKey key;
    private final SecureRandom random = new SecureRandom();

    BackupCodes(JdbcClient jdbc, ConsoleKey key) {
        this.jdbc = jdbc;
        this.key = key;
    }

    /** Replaces all codes of the staff member with new ones. */
    List<String> regenerate(UUID staff) {
        jdbc.sql("DELETE FROM staff_backup_codes WHERE staff_uuid = ?").param(staff).update();
        List<String> codes = new ArrayList<>(COUNT);
        for (int i = 0; i < COUNT; i++) {
            String code = newCode();
            codes.add(code);
            jdbc.sql("INSERT INTO staff_backup_codes (staff_uuid, code_hash) VALUES (?, ?)")
                    .params(staff, key.mac(normalize(code)))
                    .update();
        }
        return codes;
    }

    /** Uses up the code if it is one of the staff member's unused codes. */
    boolean use(UUID staff, String code) {
        String normalized = normalize(code);
        if (normalized.length() != 2 * GROUP) {
            return false;
        }
        return jdbc.sql("""
                UPDATE staff_backup_codes SET used_at = now()
                WHERE staff_uuid = ? AND code_hash = ? AND used_at IS NULL
                """)
                .params(staff, key.mac(normalized))
                .update() > 0;
    }

    int remaining(UUID staff) {
        return jdbc.sql("SELECT count(*) FROM staff_backup_codes WHERE staff_uuid = ? AND used_at IS NULL")
                .param(staff)
                .query(Integer.class)
                .single();
    }

    static boolean looksLikeBackupCode(String code) {
        return code != null && normalize(code).length() == 2 * GROUP;
    }

    private String newCode() {
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < 2 * GROUP; i++) {
            if (i == GROUP) {
                code.append('-');
            }
            code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return code.toString();
    }

    private static String normalize(String code) {
        return code.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
    }
}
