package jterm.putty;

import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.WinReg;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** PuTTY saved sessions in HKCU\Software\SimonTatham\PuTTY\Sessions. */
public class RegistrySessionStore implements SessionStore {

    private static final WinReg.HKEY ROOT = WinReg.HKEY_CURRENT_USER;
    private static final String SESSIONS = "Software\\SimonTatham\\PuTTY\\Sessions";

    @Override
    public boolean isAvailable() {
        return System.getProperty("os.name", "").toLowerCase().startsWith("windows");
    }

    @Override
    public List<String> list() {
        if (!isAvailable() || !Advapi32Util.registryKeyExists(ROOT, SESSIONS)) return List.of();
        List<String> names = new ArrayList<>();
        Arrays.stream(Advapi32Util.registryGetKeys(ROOT, SESSIONS)).map(SessionStore::unescape).forEach(names::add);
        names.sort(String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    @Override
    public boolean exists(String name) {
        return isAvailable() && Advapi32Util.registryKeyExists(ROOT, path(name));
    }

    @Override
    public Map<String, Object> read(String name) {
        if (!exists(name)) return new TreeMap<>();
        return new TreeMap<>(Advapi32Util.registryGetValues(ROOT, path(name)));
    }

    @Override
    public void write(String name, Map<String, Object> values) {
        String path = path(name);
        if (Advapi32Util.registryKeyExists(ROOT, path)) {
            Advapi32Util.registryDeleteKey(ROOT, path);
        }
        Advapi32Util.registryCreateKey(ROOT, path);
        for (Map.Entry<String, Object> e : values.entrySet()) {
            String key = e.getKey();
            Object v = e.getValue();
            if (v instanceof Integer i) {
                Advapi32Util.registrySetIntValue(ROOT, path, key, i);
            } else if (v instanceof Boolean b) {
                Advapi32Util.registrySetIntValue(ROOT, path, key, b ? 1 : 0);
            } else if (v instanceof Long l) {
                Advapi32Util.registrySetLongValue(ROOT, path, key, l);
            } else if (v instanceof byte[] bytes) {
                Advapi32Util.registrySetBinaryValue(ROOT, path, key, bytes);
            } else if (v instanceof String[] multi) {
                Advapi32Util.registrySetStringArray(ROOT, path, key, multi);
            } else if (v != null) {
                Advapi32Util.registrySetStringValue(ROOT, path, key, v.toString());
            }
        }
    }

    @Override
    public void delete(String name) {
        if (exists(name)) Advapi32Util.registryDeleteKey(ROOT, path(name));
    }

    private static String path(String name) {
        return SESSIONS + "\\" + SessionStore.escape(name);
    }
}
