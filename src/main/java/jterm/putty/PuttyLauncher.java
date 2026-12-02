package jterm.putty;

import jterm.model.Profile;
import jterm.store.AppPaths;
import jterm.store.AppSettings;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import static jterm.putty.SessionMapper.notBlank;

/**
 * Launches PuTTY for a profile.
 * <ul>
 *   <li>Everything PuTTY accepts on its command line is passed there.</li>
 *   <li>The password goes through a temporary -pwfile (never on the command line) deleted after a few seconds.</li>
 *   <li>Settings PuTTY only reads from saved sessions (proxy, GSSAPI, keyboard-interactive, ...) and jump-host
 *       profiles are written to generated saved sessions named "&lt;prefix&gt;&lt;name&gt; [&lt;id&gt;]".</li>
 * </ul>
 */
public class PuttyLauncher {

    public static final String PASSWORD_PLACEHOLDER = "<password-file>";
    public static final String COMMAND_PLACEHOLDER = "<command-file>";

    private final SessionStore sessions;
    private final AppSettings settings;
    private final Function<String, Profile> profileLookup;
    private final ScheduledExecutorService cleaner = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "jterm-tempfile-cleaner");
        t.setDaemon(true);
        return t;
    });

    public PuttyLauncher(SessionStore sessions, AppSettings settings, Function<String, Profile> profileLookup) {
        this.sessions = sessions;
        this.settings = settings;
        this.profileLookup = profileLookup;
    }

    // ---- Preview ---------------------------------------------------------------------------------------------

    /** Command line as it would be launched; secrets are replaced by placeholders, nothing is written. */
    public List<String> preview(Profile p, String plainPassword) {
        p = jterm.store.Inheritance.withDefaults(p);
        String exe = PuttyLocator.findPutty(settings.puttyPath).map(Path::toString).orElse("putty.exe");
        String load = needsGeneratedSession(p) ? generatedSessionName(p) : blankToNull(p.baseSession);
        boolean pw = p.protocol.isSsh() && notBlank(plainPassword);
        boolean cmd = p.protocol.isSsh() && notBlank(p.remoteCommand);
        return CommandBuilder.build(p, new CommandBuilder.Inputs(exe, load,
                pw ? PASSWORD_PLACEHOLDER : null, cmd ? COMMAND_PLACEHOLDER : null));
    }

    /** Explains, for the UI, which generated sessions a launch writes. */
    public List<String> generatedSessionsFor(Profile p) {
        List<String> names = new java.util.ArrayList<>();
        if (needsGeneratedSession(p)) names.add(generatedSessionName(p));
        Set<String> seen = new HashSet<>(Set.of(p.id));
        Profile cur = p;
        while (cur.proxyType.isSsh() && cur.jumpProfileId != null) {
            Profile jump = profileLookup.apply(cur.jumpProfileId);
            if (jump == null || !seen.add(jump.id)) break;
            names.add(generatedSessionName(jump));
            cur = jump;
        }
        return names;
    }

    // ---- Launch ----------------------------------------------------------------------------------------------

    public Process launch(Profile p) throws IOException {
        p = jterm.store.Inheritance.withDefaults(p);
        Path exe = PuttyLocator.findPutty(settings.puttyPath)
                .orElseThrow(() -> new IOException("putty.exe not found. Set its location in Settings."));

        String load = blankToNull(p.baseSession);
        if (needsGeneratedSession(p)) {
            load = writeGeneratedSession(p, false, new HashSet<>());
        }

        String password = p.protocol.isSsh() ? nz(p.password) : "";
        Path pwFile = notBlank(password) ? tempFile("pw-", password) : null;
        Path cmdFile = p.protocol.isSsh() && notBlank(p.remoteCommand) ? tempFile("cmd-", p.remoteCommand.strip()) : null;

        List<String> args = CommandBuilder.build(p, new CommandBuilder.Inputs(exe.toString(), load,
                pwFile == null ? null : pwFile.toString(), cmdFile == null ? null : cmdFile.toString()));
        try {
            return new ProcessBuilder(args)
                    .directory(exe.getParent().toFile())
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
        } finally {
            scheduleDelete(pwFile);
            scheduleDelete(cmdFile);
        }
    }

    /** Starts a PuTTY tool without arguments (putty.exe config dialog, pageant.exe, puttygen.exe). */
    public void startTool(String exeName) throws IOException {
        Path putty = PuttyLocator.findPutty(settings.puttyPath)
                .orElseThrow(() -> new IOException("putty.exe not found. Set its location in Settings."));
        Path exe = exeName.equalsIgnoreCase("putty.exe") ? putty : PuttyLocator.sibling(putty, exeName)
                .orElseThrow(() -> new IOException(exeName + " not found next to " + putty));
        new ProcessBuilder(exe.toString()).directory(putty.getParent().toFile()).start();
    }

    /**
     * Writes the profile as a standalone PuTTY saved session (no login password: PuTTY never stores one).
     *
     * @return the saved session's name
     */
    public String exportAsSession(Profile p, String sessionName) {
        p = jterm.store.Inheritance.withDefaults(p);
        Map<String, Object> values = baseValues(p);
        values.putAll(SessionMapper.fullValues(p, proxyHost(p, new HashSet<>(Set.of(p.id))),
                nz(p.proxyPassword)));
        sessions.write(sessionName, values);
        return sessionName;
    }

    // ---- Generated sessions ----------------------------------------------------------------------------------

    public boolean needsGeneratedSession(Profile p) {
        return !SessionMapper.registryOnlyValues(p, "", "").isEmpty()
                || (p.proxyType.isSsh() && p.jumpProfileId != null);
    }

    public String generatedSessionName(Profile p) {
        String safe = p.name == null ? "" : p.name.replaceAll("[\\\\/*?%\\p{Cntrl}]", "_").trim();
        return settings.generatedSessionPrefix + safe + " [" + shortId(p) + "]";
    }

    /** Removes the saved sessions generated for a profile (all names it ever had). */
    public void deleteGeneratedSessions(Profile p) {
        String suffix = " [" + shortId(p) + "]";
        for (String name : sessions.list()) {
            if (name.startsWith(settings.generatedSessionPrefix) && name.endsWith(suffix)) sessions.delete(name);
        }
    }

    /** Removes every saved session jterm generated. */
    public int deleteAllGeneratedSessions() {
        int count = 0;
        for (String name : sessions.list()) {
            if (name.startsWith(settings.generatedSessionPrefix) && name.matches(".* \\[[0-9a-f]{8}]$")) {
                sessions.delete(name);
                count++;
            }
        }
        return count;
    }

    /**
     * @param full write every explicit setting (jump hosts), not only those PuTTY cannot take on its command line
     */
    private String writeGeneratedSession(Profile p, boolean full, Set<String> visiting) throws IOException {
        if (!visiting.add(p.id)) {
            throw new IOException("Jump host loop detected at profile '" + p.name + "'");
        }
        String proxyHost = proxyHost(p, visiting);
        String proxyPassword = nz(p.proxyPassword);
        Map<String, Object> values = baseValues(p);
        values.putAll(full ? SessionMapper.fullValues(p, proxyHost, proxyPassword)
                : SessionMapper.registryOnlyValues(p, proxyHost, proxyPassword));
        deleteGeneratedSessions(p); // drop sessions left over from a previous name of the profile
        String name = generatedSessionName(p);
        sessions.write(name, values);
        return name;
    }

    private String proxyHost(Profile p, Set<String> visiting) {
        if (p.proxyType.isSsh() && p.jumpProfileId != null) {
            Profile jump = profileLookup.apply(p.jumpProfileId);
            if (jump != null) {
                try {
                    return writeGeneratedSession(jump, true, visiting);
                } catch (IOException e) {
                    throw new IllegalStateException(e.getMessage(), e);
                }
            }
        }
        return p.proxyHost == null ? "" : p.proxyHost.trim();
    }

    /** The base session's values (or PuTTY's Default Settings) as a starting point. */
    private Map<String, Object> baseValues(Profile p) {
        String base = notBlank(p.baseSession) && sessions.exists(p.baseSession)
                ? p.baseSession : SessionStore.DEFAULT_SETTINGS;
        return new LinkedHashMap<>(sessions.read(base));
    }

    private static String shortId(Profile p) {
        return p.id.replace("-", "").substring(0, 8).toLowerCase();
    }

    // ---- Temporary files -------------------------------------------------------------------------------------

    private Path tempFile(String prefix, String content) throws IOException {
        Path f = Files.createTempFile(AppPaths.tempDir(), prefix, ".txt");
        Files.writeString(f, content, StandardCharsets.UTF_8);
        return f;
    }

    private void scheduleDelete(Path f) {
        if (f != null) {
            cleaner.schedule(() -> deleteQuietly(f), Math.max(3, settings.tempFileLifetimeSeconds), TimeUnit.SECONDS);
        }
    }

    /** Deletes every leftover temporary file (call at startup and exit). */
    public static void purgeTempFiles() {
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(AppPaths.tempDir())) {
            ds.forEach(PuttyLauncher::deleteQuietly);
        } catch (IOException ignored) {
            // best effort
        }
    }

    private static void deleteQuietly(Path f) {
        try {
            Files.deleteIfExists(f);
        } catch (IOException ignored) {
            // file still in use; purged at next start
        }
    }

    public void shutdown() {
        cleaner.shutdownNow();
        purgeTempFiles();
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private static String blankToNull(String s) {
        return notBlank(s) ? s.trim() : null;
    }
}
