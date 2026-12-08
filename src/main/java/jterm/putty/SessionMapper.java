package jterm.putty;

import jterm.model.Profile;
import jterm.model.Profile.FlowControl;
import jterm.model.Profile.Parity;
import jterm.model.Profile.Protocol;
import jterm.model.Profile.StopBits;
import jterm.model.Profile.Toggle;
import jterm.model.Tunnel;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Maps profiles to PuTTY saved-session values (registry value names as written by PuTTY 0.84) and back.
 */
public final class SessionMapper {

    private SessionMapper() {
    }

    /**
     * Settings PuTTY cannot take on its command line. When this is non-empty the profile is launched through a
     * generated saved session.
     *
     * @param proxyHost     value for ProxyHost (a jump session name may replace the profile's host)
     * @param proxyPassword plain proxy password, or ""
     */
    public static Map<String, Object> registryOnlyValues(Profile profile, String proxyHost, String proxyPassword) {
        Profile p = jterm.store.Inheritance.withDefaults(profile);
        Map<String, Object> v = new LinkedHashMap<>();
        if (p.protocol.isSsh()) {
            toggle(v, "AuthKI", p.keyboardInteractive);
            toggle(v, "AuthTIS", p.tisAuth);
            toggle(v, "AuthGSSAPI", p.gssapiAuth);
            toggle(v, "AuthGSSAPIKEX", p.gssapiKex);
            toggle(v, "GssapiFwd", p.gssapiDelegation);
            toggle(v, "ChangeUsername", p.changeUsername);
            toggle(v, "SshNoAuth", p.bypassAuth);
            if (notBlank(p.authPlugin)) v.put("AuthPlugin", p.authPlugin.trim());
            if (p.compression == Toggle.OFF) v.put("Compression", 0);
        }
        if (p.proxyType != Profile.ProxyType.INHERIT) {
            v.put("ProxyMethod", p.proxyType.registryValue);
            if (p.proxyType != Profile.ProxyType.NONE) {
                v.put("ProxyHost", proxyHost == null ? "" : proxyHost);
                if (p.proxyPort != null) {
                    v.put("ProxyPort", p.proxyPort);
                } else if (p.proxyType.isSsh()) {
                    v.put("ProxyPort", 22);
                }
                v.put("ProxyUsername", nz(p.proxyUsername));
                v.put("ProxyPassword", nz(proxyPassword));
                if (p.proxyType.usesCommand()) v.put("ProxyTelnetCommand", nz(p.proxyCommand));
            }
        }
        if (p.proxyDns != Profile.ProxyDns.DEFAULT) v.put("ProxyDNS", p.proxyDns.registryValue);
        toggle(v, "ProxyLocalhost", p.proxyLocalhost);
        if (notBlank(p.proxyExcludes)) v.put("ProxyExcludeList", p.proxyExcludes.trim());
        if (p.logMode == Profile.LogMode.NONE || p.logMode == Profile.LogMode.PRINTABLE) {
            v.put("LogType", p.logMode.registryValue);
            if (notBlank(p.logFile)) v.put("LogFileName", p.logFile.trim());
        }
        if (p.logClash == Profile.LogClash.ASK) v.put("LogFileClash", -1);
        // keep-alive only when the profile or a group sets it, otherwise the base session's (or PuTTY's) applies;
        // PuTTY adds PingInterval (minutes, older versions) to PingIntervalSecs
        if (p.keepAliveSeconds != null) {
            v.put("PingInterval", 0);
            v.put("PingIntervalSecs", Math.max(0, p.keepAliveSeconds));
        }
        return v;
    }

    /** A saved session's keep-alive interval in seconds (PingInterval minutes plus PingIntervalSecs); 0 = off. */
    public static int keepAliveSeconds(Map<String, Object> v) {
        return Math.max(0, num(v, "PingInterval", 0)) * 60 + Math.max(0, num(v, "PingIntervalSecs", 0));
    }

    /**
     * Every explicit setting of the profile, so that the saved session works on its own (used for jump hosts and
     * for exporting a profile as a PuTTY saved session). Passwords for login are never written.
     */
    public static Map<String, Object> fullValues(Profile profile, String proxyHost, String proxyPassword) {
        Profile p = jterm.store.Inheritance.withDefaults(profile);
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("Protocol", p.protocol.registryName);
        if (p.protocol == Protocol.SERIAL) {
            v.put("SerialLine", nz(p.serialLine));
            v.put("SerialSpeed", p.serialSpeed);
            v.put("SerialDataBits", p.serialDataBits);
            v.put("SerialStopHalfbits", p.serialStopBits.halfBits);
            v.put("SerialParity", p.serialParity.ordinal());
            v.put("SerialFlowControl", p.serialFlowControl.ordinal());
        } else {
            if (notBlank(p.host)) v.put("HostName", p.host.trim());
            if (p.port != null) {
                v.put("PortNumber", p.port);
            } else if (p.protocol.defaultPort > 0) {
                v.put("PortNumber", p.protocol.defaultPort);
            }
        }
        if (notBlank(p.username)) v.put("UserName", p.username.trim());
        switch (p.addressFamily) {
            case IPV4 -> v.put("AddressFamily", 1);
            case IPV6 -> v.put("AddressFamily", 2);
            default -> { }
        }
        if (notBlank(p.logicalHost)) v.put("LogHost", p.logicalHost.trim());
        if (p.protocol.isSsh()) {
            if (notBlank(p.privateKeyFile)) v.put("PublicKeyFile", p.privateKeyFile.trim());
            if (notBlank(p.certificateFile)) v.put("DetachedCertificate", p.certificateFile.trim());
            toggle(v, "TryAgent", p.agentAuth);
            toggle(v, "AgentFwd", p.agentForwarding);
            toggle(v, "X11Forward", p.x11Forwarding);
            toggle(v, "Compression", p.compression);
            toggle(v, "ConnectionSharing", p.connectionSharing);
            if (p.pty != Toggle.DEFAULT) v.put("NoPTY", p.pty == Toggle.OFF ? 1 : 0);
            if (p.noTrivialAuth) v.put("SshNoTrivialAuth", 1);
            switch (p.sshVersion) {
                case V2 -> v.put("SshProt", 3);
                case V1 -> v.put("SshProt", 0);
                default -> { }
            }
            if (p.noShell) v.put("SshNoShell", 1);
            if (notBlank(p.remoteCommand)) v.put("RemoteCommand", p.remoteCommand.strip());
            if (!p.tunnels.isEmpty()) v.put("PortForwardings", portForwardings(p.tunnels));
            List<String> keys = p.hostKeys.stream().filter(SessionMapper::notBlank).map(String::trim).toList();
            if (!keys.isEmpty()) v.put("SSHManualHostKeys", String.join(",", keys));
        }
        if (p.logMode != Profile.LogMode.DEFAULT) {
            v.put("LogType", p.logMode.registryValue);
            if (notBlank(p.logFile)) v.put("LogFileName", p.logFile.trim());
        }
        if (p.logClash != Profile.LogClash.DEFAULT) v.put("LogFileClash", p.logClash.registryValue);
        v.putAll(registryOnlyValues(p, proxyHost, proxyPassword));
        return v;
    }

    /** PuTTY's PortForwardings value: "L8080=host:80,R2222=localhost:22,D1080=". */
    static String portForwardings(List<Tunnel> tunnels) {
        List<String> parts = new ArrayList<>();
        for (Tunnel t : tunnels) {
            String key = t.type.code + t.listenSpec();
            parts.add(escapeMapPart(key) + "=" + escapeMapPart(t.destinationSpec()));
        }
        return String.join(",", parts);
    }

    private static String escapeMapPart(String s) {
        return s.replace("\\", "\\\\").replace(",", "\\,").replace("=", "\\=");
    }

    /** Builds a profile from an existing saved session; the session stays linked as the profile's base session. */
    public static Profile fromSession(String sessionName, Map<String, Object> v) {
        Profile p = new Profile();
        p.name = sessionName;
        p.baseSession = sessionName;
        p.protocol = Protocol.fromRegistry(str(v, "Protocol", "ssh"));
        p.host = str(v, "HostName", "");
        int port = num(v, "PortNumber", p.protocol.defaultPort);
        p.port = port > 0 && port != p.protocol.defaultPort ? port : null;
        p.username = str(v, "UserName", "");
        p.privateKeyFile = str(v, "PublicKeyFile", "");
        p.certificateFile = str(v, "DetachedCertificate", "");
        if (p.protocol == Protocol.SERIAL) {
            p.serialLine = str(v, "SerialLine", "COM1");
            p.serialSpeed = num(v, "SerialSpeed", 9600);
            p.serialDataBits = num(v, "SerialDataBits", 8);
            int half = num(v, "SerialStopHalfbits", 2);
            p.serialStopBits = half == 3 ? StopBits.ONE_AND_HALF : half == 4 ? StopBits.TWO : StopBits.ONE;
            p.serialParity = Parity.values()[clamp(num(v, "SerialParity", 0), Parity.values().length)];
            p.serialFlowControl = FlowControl.values()[clamp(num(v, "SerialFlowControl", 1), FlowControl.values().length)];
        }
        return p;
    }

    private static void toggle(Map<String, Object> v, String key, Toggle t) {
        if (t != Toggle.DEFAULT) v.put(key, t == Toggle.ON ? 1 : 0);
    }

    private static int clamp(int i, int size) {
        return i < 0 || i >= size ? 0 : i;
    }

    private static String str(Map<String, Object> v, String key, String def) {
        Object o = v.get(key);
        return o == null ? def : o.toString();
    }

    private static int num(Map<String, Object> v, String key, int def) {
        Object o = v.get(key);
        if (o instanceof Number n) return n.intValue();
        try {
            return o == null ? def : Integer.parseInt(o.toString().trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
