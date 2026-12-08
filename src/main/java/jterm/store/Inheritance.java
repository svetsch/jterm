package jterm.store;

import jterm.model.Profile;
import jterm.model.UserAccount;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * How profiles inherit options from their groups.
 * <ul>
 *   <li>Every option a profile (or group) leaves unset is taken from its group, then from that group's parent,
 *       and so on. See {@link Profile} for what "unset" means.</li>
 *   <li>A profile or group that selects a saved user takes all its credentials (user name, passwords, key,
 *       certificate) from that user: credentials set further up are not mixed in. Credentials set on the
 *       profile itself still override the user's.</li>
 *   <li>Name, notes and group are never inherited. Commands add up instead of being replaced.</li>
 *   <li>Options nobody sets get the defaults of {@link #withDefaults(Profile)}.</li>
 * </ul>
 */
public final class Inheritance {

    /** Identity fields: never inherited. */
    static final Set<String> NOT_INHERITED = Set.of("id", "name", "groupId", "group", "notes", "lastUsed", "commands");
    /** Supplied together by a selected user. */
    public static final List<String> CREDENTIALS =
            List.of("username", "password", "sudoPassword", "privateKeyFile", "certificateFile");

    private static final List<Field> FIELDS = new ArrayList<>();

    static {
        for (Field f : Profile.class.getFields()) {
            if (!Modifier.isStatic(f.getModifiers()) && !NOT_INHERITED.contains(f.getName())) FIELDS.add(f);
        }
    }

    private Inheritance() {
    }

    /** Names of the inheritable options. */
    public static List<String> optionNames() {
        return FIELDS.stream().map(Field::getName).toList();
    }

    public static boolean isUnset(Object value) {
        if (value == null) return true;
        if (value instanceof String s) return s.isEmpty();
        if (value instanceof Collection<?> c) return c.isEmpty();
        if (value instanceof Float f) return f == 0f;
        if (value instanceof Enum<?> e) return e.name().equals("DEFAULT") || e.name().equals("INHERIT");
        return false;
    }

    /** Whether the profile or group sets this option itself. */
    public static boolean isSet(Profile p, String option) {
        return !isUnset(get(p, option));
    }

    public static Object get(Profile p, String option) {
        try {
            return Profile.class.getField(option).get(p);
        } catch (ReflectiveOperationException e) {
            throw new IllegalArgumentException(option, e);
        }
    }

    /** A copy of the node with its user's credentials filled in where the node sets none. */
    public static Profile withUser(Profile node, UserAccount user) {
        Profile r = Json.copy(node, Profile.class);
        if (user == null) return r;
        if (r.username == null || r.username.isEmpty()) r.username = nz(user.username);
        if (r.password == null || r.password.isEmpty()) r.password = user.password;
        if (r.sudoPassword == null || r.sudoPassword.isEmpty()) r.sudoPassword = user.sudoPassword;
        if (r.privateKeyFile == null || r.privateKeyFile.isEmpty()) r.privateKeyFile = nz(user.privateKeyFile);
        if (r.certificateFile == null || r.certificateFile.isEmpty()) r.certificateFile = nz(user.certificateFile);
        return r;
    }

    /**
     * A copy of {@code child} whose unset options come from {@code parent}. When the child selects a user, its
     * credentials are kept as they are, even empty ones.
     */
    public static Profile merge(Profile child, Profile parent) {
        Profile r = Json.copy(child, Profile.class);
        if (parent == null) return r;
        boolean ownCredentials = child.userId != null && !child.userId.isEmpty();
        try {
            for (Field f : FIELDS) {
                if (ownCredentials && CREDENTIALS.contains(f.getName())) continue;
                if (isUnset(f.get(r))) f.set(r, f.get(parent));
            }
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
        return Json.copy(r, Profile.class);
    }

    /** A copy with the options nobody set replaced by their defaults, ready to connect. */
    public static Profile withDefaults(Profile p) {
        Profile r = Json.copy(p, Profile.class);
        if (r.protocol == null) r.protocol = Profile.DEFAULT_PROTOCOL;
        if (r.serialLine == null || r.serialLine.isBlank()) r.serialLine = Profile.DEFAULT_SERIAL_LINE;
        if (r.serialSpeed == null || r.serialSpeed <= 0) r.serialSpeed = Profile.DEFAULT_SERIAL_SPEED;
        if (r.serialDataBits == null) r.serialDataBits = Profile.DEFAULT_SERIAL_DATA_BITS;
        if (r.serialStopBits == null) r.serialStopBits = Profile.DEFAULT_STOP_BITS;
        if (r.serialParity == null) r.serialParity = Profile.DEFAULT_PARITY;
        if (r.serialFlowControl == null) r.serialFlowControl = Profile.DEFAULT_FLOW_CONTROL;
        if (r.terminalType == null || r.terminalType.isBlank()) r.terminalType = Profile.DEFAULT_TERMINAL_TYPE;
        if (r.charset == null || r.charset.isBlank()) r.charset = Profile.DEFAULT_CHARSET;
        // keepAliveSeconds stays null when nobody sets it (Profile.effectiveKeepAlive() applies the default), so
        // that PuTTY mode keeps PuTTY's own keep-alive setting then
        if (r.noTrivialAuth == null) r.noTrivialAuth = false;
        if (r.noShell == null) r.noShell = false;
        if (r.restrictAcl == null) r.restrictAcl = false;
        if (r.verbose == null) r.verbose = false;
        for (String s : List.of("host", "username", "baseSession", "privateKeyFile", "certificateFile", "authPlugin",
                "remoteCommand", "logicalHost", "proxyHost", "proxyUsername", "proxyCommand", "proxyExcludes",
                "logFile", "preConnectCommand", "extraArgs", "antiIdleText", "terminalTheme", "foregroundColor", "backgroundColor",
                "fontFamily", "notes", "name")) {
            try {
                Field f = Profile.class.getField(s);
                if (f.get(r) == null) f.set(r, "");
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }
        if (r.hostKeys == null) r.hostKeys = new ArrayList<>();
        if (r.tunnels == null) r.tunnels = new ArrayList<>();
        if (r.commands == null) r.commands = new ArrayList<>();
        return r;
    }

    /**
     * Version 1 profiles stored every option, with the defaults written out. Clears the values that were
     * defaults then, so that they are inherited from groups like the options left empty.
     */
    public static void clearVersion1Defaults(Profile p) {
        if (p.protocol == Profile.Protocol.SSH) p.protocol = null;
        if ("COM1".equals(p.serialLine)) p.serialLine = "";
        if (Integer.valueOf(9600).equals(p.serialSpeed)) p.serialSpeed = null;
        if (Integer.valueOf(8).equals(p.serialDataBits)) p.serialDataBits = null;
        if (p.serialStopBits == Profile.StopBits.ONE) p.serialStopBits = null;
        if (p.serialParity == Profile.Parity.NONE) p.serialParity = null;
        if (p.serialFlowControl == Profile.FlowControl.XON_XOFF) p.serialFlowControl = null;
        if ("xterm-256color".equals(p.terminalType)) p.terminalType = "";
        if ("UTF-8".equals(p.charset)) p.charset = "";
        if (Integer.valueOf(30).equals(p.keepAliveSeconds)) p.keepAliveSeconds = null;
        if (Boolean.FALSE.equals(p.noTrivialAuth)) p.noTrivialAuth = null;
        if (Boolean.FALSE.equals(p.noShell)) p.noShell = null;
        if (Boolean.FALSE.equals(p.restrictAcl)) p.restrictAcl = null;
        if (Boolean.FALSE.equals(p.verbose)) p.verbose = null;
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
