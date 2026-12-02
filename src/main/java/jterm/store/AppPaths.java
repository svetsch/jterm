package jterm.store;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Locations of jterm's data. Override the data directory with -Djterm.home=... */
public final class AppPaths {

    private AppPaths() {
    }

    public static Path dataDir() {
        String override = System.getProperty("jterm.home");
        Path dir;
        if (override != null && !override.isBlank()) {
            dir = Path.of(override);
        } else {
            String appData = System.getenv("APPDATA");
            dir = appData != null ? Path.of(appData, "jterm") : Path.of(System.getProperty("user.home"), ".jterm");
        }
        return ensure(dir);
    }

    /** Directory for short-lived files handed to PuTTY (password and remote command files). */
    public static Path tempDir() {
        String localAppData = System.getenv("LOCALAPPDATA");
        Path dir = localAppData != null ? Path.of(localAppData, "jterm", "tmp") : dataDir().resolve("tmp");
        return ensure(dir);
    }

    /** Profiles and commands, encrypted with the master password. */
    public static Path profilesFile() {
        return dataDir().resolve("profiles.vault");
    }

    /** SSH host keys accepted in the built-in terminal (OpenSSH known_hosts format). */
    public static Path knownHostsFile() {
        return dataDir().resolve("known_hosts");
    }

    public static Path settingsFile() {
        return dataDir().resolve("settings.json");
    }

    private static Path ensure(Path dir) {
        try {
            return Files.createDirectories(dir);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot create " + dir, e);
        }
    }
}
