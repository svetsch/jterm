package jterm;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/** Version and git commit the application was built from (jterm/build.properties, filtered by Maven). */
public final class BuildInfo {

    private static final Properties PROPS = load();

    private BuildInfo() {
    }

    private static Properties load() {
        Properties p = new Properties();
        try (InputStream in = BuildInfo.class.getResourceAsStream("/jterm/build.properties")) {
            if (in != null) p.load(in);
        } catch (IOException ignored) {
            // values stay "unknown"
        }
        return p;
    }

    /** A value, or "unknown" when the build had no such information (e.g. not built from a git checkout). */
    public static String get(String key) {
        String v = PROPS.getProperty(key, "");
        return v.isBlank() || v.startsWith("${") ? "unknown" : v.trim();
    }

    public static String version() {
        return get("version");
    }

    /** Short commit id, with "-dirty" when built with uncommitted changes. */
    public static String commit() {
        String c = get("commit");
        return "true".equals(get("dirty")) && !"unknown".equals(c) ? c + "-dirty" : c;
    }

    /** e.g. "1.0.0-SNAPSHOT (c40ab00)" */
    public static String summary() {
        return version() + " (" + commit() + ")";
    }
}
