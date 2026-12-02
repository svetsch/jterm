package jterm.putty;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Finds putty.exe and its sibling tools. */
public final class PuttyLocator {

    private PuttyLocator() {
    }

    public static Optional<Path> findPutty(String configured) {
        if (configured != null && !configured.isBlank()) {
            Path p = Path.of(configured.trim());
            return Files.isRegularFile(p) ? Optional.of(p) : Optional.empty();
        }
        List<Path> candidates = new ArrayList<>();
        for (String env : List.of("ProgramFiles", "ProgramFiles(x86)", "ProgramW6432")) {
            String dir = System.getenv(env);
            if (dir != null) candidates.add(Path.of(dir, "PuTTY", "putty.exe"));
        }
        String local = System.getenv("LOCALAPPDATA");
        if (local != null) candidates.add(Path.of(local, "Programs", "PuTTY", "putty.exe"));
        String path = System.getenv("PATH");
        if (path != null) {
            for (String dir : path.split(File.pathSeparator)) {
                if (!dir.isBlank()) {
                    try {
                        candidates.add(Path.of(dir.trim(), "putty.exe"));
                    } catch (RuntimeException ignored) {
                        // invalid PATH entry
                    }
                }
            }
        }
        return candidates.stream().filter(Files::isRegularFile).findFirst();
    }

    /** e.g. pageant.exe or puttygen.exe next to putty.exe. */
    public static Optional<Path> sibling(Path putty, String exe) {
        Path p = putty.resolveSibling(exe);
        return Files.isRegularFile(p) ? Optional.of(p) : Optional.empty();
    }
}
