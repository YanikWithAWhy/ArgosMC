package dev.argos.core.console.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.argos.core.CoreIntegrationTest;
import dev.argos.core.staff.TestRoles;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class PasswordStorageTest extends CoreIntegrationTest {

    @Autowired
    Passwords passwords;

    @Autowired
    ConsoleKey key;

    @Autowired
    PasswordHashUpgrade upgrade;

    @Autowired
    TestAccounts accounts;

    @Test
    void storedHashIsEncryptedWithAKeyOfItsOwn() {
        String stored = passwords.hash(TestAccounts.PASSWORD);

        assertTrue(stored.startsWith("v1:"), stored);
        assertTrue(key.decryptPasswordHash(stored).startsWith("{pbkdf2-sha256}"));
        assertThrows(IllegalStateException.class, () -> key.decrypt(stored));
        assertTrue(passwords.matches(TestAccounts.PASSWORD, stored));
        assertFalse(passwords.matches("wrong horse battery staple", stored));
    }

    @Test
    void unreadableHashIsAWrongPasswordNotAnError() {
        String otherKey = key.encrypt(key.decryptPasswordHash(passwords.hash(TestAccounts.PASSWORD)));

        assertFalse(passwords.matches(TestAccounts.PASSWORD, otherKey));
        assertFalse(passwords.matches(TestAccounts.PASSWORD, null));
    }

    @Test
    void hashesFromBeforeAreEncryptedAndStillMatch() {
        UUID member = oldAccount();
        String plain = storedHash(member);

        upgrade.encryptOldHashes();

        String encrypted = storedHash(member);
        assertEquals(plain, key.decryptPasswordHash(encrypted));
        assertTrue(passwords.matches(TestAccounts.PASSWORD, encrypted));

        upgrade.encryptOldHashes();
        assertEquals(encrypted, storedHash(member), "only once");
    }

    @Test
    void hashesStayAsTheyAreWhileTheKeyIsNotTheOneOfTheAccount() {
        UUID member = oldAccount();
        String plain = storedHash(member);
        String secret = jdbc.sql("SELECT totp_secret FROM console_accounts WHERE staff_uuid = ?").param(member)
                .query(String.class).single();
        setSecret(member, key.encryptPasswordHash("made with another key"));

        upgrade.encryptOldHashes();
        assertEquals(plain, storedHash(member));

        setSecret(member, secret);
        upgrade.encryptOldHashes();
        assertTrue(passwords.matches(TestAccounts.PASSWORD, storedHash(member)), "once the right key is back");
    }

    /** An account as it was stored before password hashes were encrypted. */
    private UUID oldAccount() {
        UUID member = staffMember(TestRoles.MODERATOR).id();
        accounts.createActive(member);
        jdbc.sql("UPDATE console_accounts SET password_hash = ? WHERE staff_uuid = ?")
                .params(key.decryptPasswordHash(storedHash(member)), member)
                .update();
        return member;
    }

    private void setSecret(UUID member, String encrypted) {
        jdbc.sql("UPDATE console_accounts SET totp_secret = ? WHERE staff_uuid = ?").params(encrypted, member).update();
    }

    private String storedHash(UUID member) {
        return jdbc.sql("SELECT password_hash FROM console_accounts WHERE staff_uuid = ?").param(member)
                .query(String.class).single();
    }
}
