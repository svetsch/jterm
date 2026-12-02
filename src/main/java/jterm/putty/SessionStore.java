package jterm.putty;

import java.util.List;
import java.util.Map;

/** Access to PuTTY saved sessions (names are the human-readable, unescaped names). */
public interface SessionStore {

    String DEFAULT_SETTINGS = "Default Settings";

    boolean isAvailable();

    List<String> list();

    boolean exists(String name);

    /** @return values keyed by PuTTY setting name: Integer (DWORD), String, byte[] etc.; empty if missing. */
    Map<String, Object> read(String name);

    /** Replaces the whole session with the given values. */
    void write(String name, Map<String, Object> values);

    void delete(String name);

    /** PuTTY's escaping of session names into registry key names. */
    static String escape(String name) {
        StringBuilder out = new StringBuilder();
        boolean canDot = false;
        for (char c : name.toCharArray()) {
            if (c == ' ' || c == '\\' || c == '*' || c == '?' || c == '%' || c < ' ' || (c == '.' && !canDot)) {
                out.append('%').append(String.format("%02X", (int) c & 0xFF));
            } else {
                out.append(c);
            }
            canDot = true;
        }
        return out.toString();
    }

    static String unescape(String key) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            if (c == '%' && i + 2 < key.length()) {
                String hex = key.substring(i + 1, i + 3);
                try {
                    out.append((char) Integer.parseInt(hex, 16));
                    i += 2;
                    continue;
                } catch (NumberFormatException ignored) {
                    // fall through: literal '%'
                }
            }
            out.append(c);
        }
        return out.toString();
    }
}
