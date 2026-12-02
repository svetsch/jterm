package jterm.store;

import jterm.model.Profile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ProfileStoreTest {

    @Test
    void roundTripEncryptedWithMasterPassword(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("profiles.vault");
        ProfileStore store = new ProfileStore(new Vault(file));
        store.create("correct horse".toCharArray());
        Profile p = new Profile();
        p.name = "web";
        p.host = "web.example.com";
        p.password = "s3cr3t-Pa55";
        store.put(p);
        store.save();

        String onDisk = Files.readString(file, StandardCharsets.UTF_8);
        assertFalse(onDisk.contains("s3cr3t"), "password must not be stored in clear");
        assertFalse(onDisk.contains("web.example.com"), "profiles must not be stored in clear");

        ProfileStore reopened = new ProfileStore(new Vault(file));
        reopened.unlock("correct horse".toCharArray());
        assertEquals("s3cr3t-Pa55", reopened.find(p.id).orElseThrow().password);
        assertEquals(3, reopened.globalCommands().size());

        assertThrows(Vault.WrongPasswordException.class,
                () -> new ProfileStore(new Vault(file)).unlock("wrong".toCharArray()));
    }

    @Test
    void changePasswordReencrypts(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("profiles.vault");
        ProfileStore store = new ProfileStore(new Vault(file));
        store.create("first password".toCharArray());
        store.changePassword("second password".toCharArray());
        assertThrows(Vault.WrongPasswordException.class,
                () -> new ProfileStore(new Vault(file)).unlock("first password".toCharArray()));
        new ProfileStore(new Vault(file)).unlock("second password".toCharArray());
    }

    @Test
    void tamperingIsDetected(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("profiles.vault");
        ProfileStore store = new ProfileStore(new Vault(file));
        store.create("a good password".toCharArray());
        String json = Files.readString(file).replace("\"iterations\" : 600000", "\"iterations\" : 600001");
        Files.writeString(file, json);
        assertThrows(Vault.WrongPasswordException.class,
                () -> new ProfileStore(new Vault(file)).unlock("a good password".toCharArray()));
    }
}
