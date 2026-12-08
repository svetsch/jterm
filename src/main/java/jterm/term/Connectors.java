package jterm.term;

import jterm.model.Profile;
import jterm.putty.SessionMapper;
import jterm.putty.SessionStore;

import java.nio.file.Path;
import java.util.Map;
import java.util.function.Function;

/** Creates the built-in client for a profile. */
public final class Connectors {

    private Connectors() {
    }

    /** Whether the built-in terminal can open this kind of connection. */
    public static boolean supports(Profile.Protocol protocol) {
        return switch (protocol) {
            case SSH, TELNET, RLOGIN, RAW, SERIAL -> true;
            case SSH_CONNECTION, SUPDUP -> false;
        };
    }

    public static Connector create(Profile profile, FxPrompts prompts, Path knownHosts,
                                   Function<String, Profile> profileLookup) {
        Profile p = jterm.store.Inheritance.withDefaults(profile);
        return switch (p.protocol) {
            case SSH -> new SshConnector(p, prompts, knownHosts, profileLookup);
            case TELNET -> new SocketConnectors.Telnet(p, prompts);
            case RLOGIN -> new SocketConnectors.Rlogin(p, prompts);
            case RAW -> new SocketConnectors.Raw(p, prompts);
            case SERIAL -> new SocketConnectors.Serial(p, prompts);
            case SSH_CONNECTION, SUPDUP -> throw new IllegalArgumentException(
                    p.protocol.label + " is only supported in PuTTY mode.");
        };
    }

    /**
     * Fills the profile's blank fields from its base PuTTY saved session (host, port, user, key, proxy), so that
     * imported profiles work in the built-in terminal too.
     */
    public static Profile withBaseSession(Profile profile, SessionStore sessions) {
        Profile p = jterm.store.Inheritance.withDefaults(profile);
        if (p.baseSession == null || p.baseSession.isBlank() || !sessions.isAvailable()
                || !sessions.exists(p.baseSession)) {
            return p;
        }
        Map<String, Object> v = sessions.read(p.baseSession);
        Profile base = SessionMapper.fromSession(p.baseSession, v);
        Profile r = jterm.store.Json.copy(p, Profile.class);
        if (r.host.isBlank()) {
            r.host = base.host;
            r.protocol = base.protocol;
        }
        if (r.port == null) r.port = base.port;
        if (r.username.isBlank()) r.username = base.username;
        if (r.privateKeyFile.isBlank()) r.privateKeyFile = base.privateKeyFile;
        // the base session's keep-alive, unless the profile or its groups set one
        int ping = SessionMapper.keepAliveSeconds(v);
        if (r.keepAliveSeconds == null && ping > 0) r.keepAliveSeconds = ping;
        if (r.protocol == Profile.Protocol.SERIAL && base.protocol == Profile.Protocol.SERIAL && r.host.isBlank()) {
            r.serialLine = base.serialLine;
            r.serialSpeed = base.serialSpeed;
        }
        if (r.proxyType == Profile.ProxyType.INHERIT && v.get("ProxyMethod") instanceof Integer method) {
            for (Profile.ProxyType t : Profile.ProxyType.values()) {
                if (t.registryValue == method) r.proxyType = t;
            }
            r.proxyHost = String.valueOf(v.getOrDefault("ProxyHost", ""));
            if (v.get("ProxyPort") instanceof Integer pp) r.proxyPort = pp;
            r.proxyUsername = String.valueOf(v.getOrDefault("ProxyUsername", ""));
            r.proxyPassword = String.valueOf(v.getOrDefault("ProxyPassword", ""));
            r.proxyCommand = String.valueOf(v.getOrDefault("ProxyTelnetCommand", ""));
        }
        return r;
    }
}
