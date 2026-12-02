package jterm.putty;

import jterm.model.Profile;
import jterm.model.Profile.Protocol;
import jterm.model.Profile.Toggle;
import jterm.model.Tunnel;

import java.util.ArrayList;
import java.util.List;

import static jterm.putty.SessionMapper.notBlank;

/** Builds the putty.exe command line for a profile (PuTTY 0.84 options). */
public final class CommandBuilder {

    /**
     * @param puttyExe          path to putty.exe
     * @param loadSession       saved session to load first (-load), or null
     * @param passwordFile      file holding the password (-pwfile), or null
     * @param remoteCommandFile file holding the remote command (-m), or null
     */
    public record Inputs(String puttyExe, String loadSession, String passwordFile, String remoteCommandFile) {
    }

    private CommandBuilder() {
    }

    public static List<String> build(Profile profile, Inputs in) {
        Profile p = jterm.store.Inheritance.withDefaults(profile);
        List<String> a = new ArrayList<>();
        a.add(in.puttyExe());
        if (notBlank(in.loadSession())) {
            // -load must come first: it replaces all settings parsed before it.
            a.add("-load");
            a.add(in.loadSession());
        }

        boolean serial = p.protocol == Protocol.SERIAL;
        String target = serial ? trim(p.serialLine) : trim(p.host);
        boolean hasTarget = !target.isEmpty();
        // A profile with only a base session and no host just loads that session (and its protocol).
        if (hasTarget || !notBlank(in.loadSession())) {
            a.add(p.protocol.option);
        }
        if (serial) {
            a.add("-sercfg");
            a.add(serialConfig(p));
        } else if (p.port != null && p.port > 0) {
            a.add("-P");
            a.add(String.valueOf(p.port));
        }
        if (notBlank(p.username) && !serial) {
            a.add("-l");
            a.add(p.username.trim());
        }
        switch (p.addressFamily) {
            case IPV4 -> a.add("-4");
            case IPV6 -> a.add("-6");
            default -> { }
        }

        if (p.protocol.isSsh()) {
            sshOptions(p, in, a);
        }

        if (notBlank(p.logicalHost)) {
            a.add("-loghost");
            a.add(p.logicalHost.trim());
        }
        if (p.logMode.option != null && notBlank(p.logFile)) {
            a.add(p.logMode.option);
            a.add(p.logFile.trim());
        }
        if (p.logClash.option != null) a.add(p.logClash.option);
        if (notBlank(p.preConnectCommand)) {
            a.add("-preconnectcommand");
            a.add(p.preConnectCommand.trim());
        }
        if (p.restrictAcl) a.add("-restrict-acl");
        if (p.verbose) a.add("-v");
        a.addAll(splitArgs(p.extraArgs));

        if (hasTarget) a.add(target);
        return a;
    }

    private static void sshOptions(Profile p, Inputs in, List<String> a) {
        if (notBlank(in.passwordFile())) {
            a.add("-pwfile");
            a.add(in.passwordFile());
        }
        if (notBlank(p.privateKeyFile)) {
            a.add("-i");
            a.add(p.privateKeyFile.trim());
        }
        if (notBlank(p.certificateFile)) {
            a.add("-cert");
            a.add(p.certificateFile.trim());
        }
        flag(a, p.agentAuth, "-agent", "-noagent");
        if (p.noTrivialAuth) a.add("-no-trivial-auth");
        switch (p.sshVersion) {
            case V2 -> a.add("-2");
            case V1 -> a.add("-1");
            default -> { }
        }
        if (p.compression == Toggle.ON) a.add("-C");
        flag(a, p.agentForwarding, "-A", "-a");
        flag(a, p.x11Forwarding, "-X", "-x");
        flag(a, p.pty, "-t", "-T");
        flag(a, p.connectionSharing, "-share", "-noshare");
        if (p.noShell) a.add("-N");
        if (notBlank(in.remoteCommandFile())) {
            a.add("-m");
            a.add(in.remoteCommandFile());
        }
        for (Tunnel t : p.tunnels) {
            a.add("-" + t.type.code);
            a.add(t.commandLineSpec());
        }
        for (String key : p.hostKeys) {
            if (notBlank(key)) {
                a.add("-hostkey");
                a.add(key.trim());
            }
        }
    }

    /** e.g. "9600,8,n,1,X" */
    public static String serialConfig(Profile p) {
        return p.serialSpeed + "," + p.serialDataBits + "," + p.serialParity.code + ","
                + p.serialStopBits.label + "," + p.serialFlowControl.code;
    }

    private static void flag(List<String> a, Toggle t, String on, String off) {
        if (t == Toggle.ON) a.add(on);
        else if (t == Toggle.OFF) a.add(off);
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }

    /** Splits on whitespace; double quotes group words. */
    public static List<String> splitArgs(String s) {
        List<String> out = new ArrayList<>();
        if (s == null) return out;
        StringBuilder cur = new StringBuilder();
        boolean quoted = false;
        boolean any = false;
        for (char c : s.toCharArray()) {
            if (c == '"') {
                quoted = !quoted;
                any = true;
            } else if (Character.isWhitespace(c) && !quoted) {
                if (any) {
                    out.add(cur.toString());
                    cur.setLength(0);
                    any = false;
                }
            } else {
                cur.append(c);
                any = true;
            }
        }
        if (any) out.add(cur.toString());
        return out;
    }

    /** Human-readable command line, quoting arguments that contain spaces. */
    public static String toDisplayString(List<String> args) {
        StringBuilder sb = new StringBuilder();
        for (String arg : args) {
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(arg.isEmpty() || arg.matches(".*[\\s\"].*") ? '"' + arg.replace("\"", "\\\"") + '"' : arg);
        }
        return sb.toString();
    }
}
