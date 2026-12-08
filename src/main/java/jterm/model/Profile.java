package jterm.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A remote connection profile, or the settings of a profile group. Every option PuTTY supports for starting a
 * session is represented here.
 * <p>
 * Every option has an "unset" value: {@code null}, an empty string or list, 0 for the font size, or the
 * {@code DEFAULT}/{@code INHERIT} constant of its enum. An unset option is inherited from the profile's group
 * (and its parent groups, see {@code jterm.store.Inheritance}); when no group sets it either, PuTTY options are
 * left to the base saved session (or PuTTY's "Default Settings") and the others take the defaults below.
 * Secrets are kept in clear in memory; the whole profile file is encrypted with the master password
 * (see {@code jterm.store.Vault}).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class Profile {

    // ---- Identity -------------------------------------------------------------------------------------------
    public String id = UUID.randomUUID().toString();
    public String name = "New profile";
    /** Group (a group profile) this profile or group belongs to; null = top level. */
    public String groupId;
    /** Group name of version 1 profiles, only read to migrate them. */
    public String group;
    public String notes = "";
    public long lastUsed;

    // ---- Session --------------------------------------------------------------------------------------------
    /** null = inherited, SSH by default. */
    public Protocol protocol;
    public String host = "";
    /** null = protocol default (or the base session's port). */
    public Integer port;
    /** Saved user ({@link UserAccount}) supplying user name, passwords, key and certificate. */
    public String userId;
    public String username = "";
    /** PuTTY saved session loaded first (-load); every explicit option of this profile overrides it. */
    public String baseSession = "";
    /** How the profile is opened: in a jterm terminal tab or in a PuTTY window. */
    public RunMode runMode = RunMode.DEFAULT;

    // ---- Authentication (SSH) ------------------------------------------------------------------------------
    /** Login password (PuTTY gets it through a short-lived -pwfile). */
    public String password;
    /** Password typed for sudo prompts by predefined commands; empty = use the login password. */
    public String sudoPassword;
    /** PuTTY private key (.ppk), or a public key when the private key is held by Pageant (-i). */
    public String privateKeyFile = "";
    /** Detached certificate for the key (-cert). */
    public String certificateFile = "";
    /** Attempt authentication using Pageant (-agent / -noagent). */
    public Toggle agentAuth = Toggle.DEFAULT;
    /** Attempt keyboard-interactive authentication (AuthKI). */
    public Toggle keyboardInteractive = Toggle.DEFAULT;
    /** Attempt TIS or CryptoCard authentication, SSH-1 (AuthTIS). */
    public Toggle tisAuth = Toggle.DEFAULT;
    /** Attempt GSSAPI (Kerberos) user authentication (AuthGSSAPI). */
    public Toggle gssapiAuth = Toggle.DEFAULT;
    /** Attempt GSSAPI key exchange (AuthGSSAPIKEX). */
    public Toggle gssapiKex = Toggle.DEFAULT;
    /** Allow GSSAPI credential delegation (GssapiFwd). */
    public Toggle gssapiDelegation = Toggle.DEFAULT;
    /** Allow attempted changes of username in SSH-2 (ChangeUsername). */
    public Toggle changeUsername = Toggle.DEFAULT;
    /** Bypass authentication entirely (SshNoAuth). */
    public Toggle bypassAuth = Toggle.DEFAULT;
    /** Disconnect if authentication succeeds trivially (-no-trivial-auth). */
    public Boolean noTrivialAuth;
    /** Authentication plugin command (AuthPlugin). */
    public String authPlugin = "";

    // ---- SSH connection --------------------------------------------------------------------------------------
    public SshVersion sshVersion = SshVersion.DEFAULT;
    public AddressFamily addressFamily = AddressFamily.DEFAULT;
    public Toggle compression = Toggle.DEFAULT;
    public Toggle agentForwarding = Toggle.DEFAULT;
    public Toggle x11Forwarding = Toggle.DEFAULT;
    public Toggle pty = Toggle.DEFAULT;
    public Toggle connectionSharing = Toggle.DEFAULT;
    /** Do not start a shell or command at all (-N). */
    public Boolean noShell;
    /** Remote command, passed through a short-lived -m file. */
    public String remoteCommand = "";
    /** Logical host name used for host key caching (-loghost). */
    public String logicalHost = "";
    /** Manually accepted host key fingerprints (-hostkey, repeatable). */
    public List<String> hostKeys = new ArrayList<>();
    public List<Tunnel> tunnels = new ArrayList<>();

    // ---- Proxy -----------------------------------------------------------------------------------------------
    public ProxyType proxyType = ProxyType.INHERIT;
    public String proxyHost = "";
    public Integer proxyPort;
    public String proxyUsername = "";
    /** PuTTY can only read it from a saved session, so it is written to the generated session. */
    public String proxyPassword;
    /** For SSH proxy types: another profile used as the jump host (takes precedence over proxyHost). */
    public String jumpProfileId;
    /** Telnet proxy command, local proxy command or remote command / subsystem for SSH proxies. */
    public String proxyCommand = "";
    public ProxyDns proxyDns = ProxyDns.DEFAULT;
    public Toggle proxyLocalhost = Toggle.DEFAULT;
    public String proxyExcludes = "";

    // ---- Serial ----------------------------------------------------------------------------------------------
    // (empty / null = inherited, then the DEFAULT_* values)
    public String serialLine = "";
    public Integer serialSpeed;
    public Integer serialDataBits;
    public StopBits serialStopBits;
    public Parity serialParity;
    public FlowControl serialFlowControl;

    // ---- Logging and advanced --------------------------------------------------------------------------------
    public LogMode logMode = LogMode.DEFAULT;
    /** Log file name; PuTTY expands &amp;H (host), &amp;Y &amp;M &amp;D &amp;T (date/time), &amp;P (port). */
    public String logFile = "";
    public LogClash logClash = LogClash.DEFAULT;
    public String preConnectCommand = "";
    public Boolean restrictAcl;
    public Boolean verbose;
    /** Additional raw command-line arguments, appended as-is (double quotes group words). */
    public String extraArgs = "";

    // ---- Built-in terminal -----------------------------------------------------------------------------------
    /** Empty = inherited, {@link #DEFAULT_TERMINAL_TYPE} by default. */
    public String terminalType = "";
    /** Empty = inherited, UTF-8 by default. */
    public String charset = "";
    /**
     * Seconds between keep-alive packets, which stop firewalls, NAT routers and servers from dropping an idle
     * connection: SSH keep-alive messages, Telnet NOP, TCP keep-alive for Rlogin and Raw. In PuTTY mode it is
     * PuTTY's "Seconds between keepalives" when set on the profile or a group. 0 = off, null = inherited
     * ({@link #DEFAULT_KEEP_ALIVE} by default, see {@link #effectiveKeepAlive()}).
     */
    public Integer keepAliveSeconds;
    /**
     * Anti-idle: after this many seconds without typing, the built-in terminal sends {@link #antiIdleText}, for
     * servers that log idle sessions out. 0 = off, null = inherited (off by default).
     */
    public Integer antiIdleSeconds;
    /**
     * What anti-idle sends, with the escapes \r \n \t \0 \e \\ and \xHH (see {@link #unescape}). Empty = inherited,
     * a NUL character by default.
     */
    public String antiIdleText = "";
    // ---- Appearance (empty / 0 = application default) ---------------------------------------------------------
    /** Terminal colour scheme name, see {@link TerminalTheme#BUILT_IN}. */
    public String terminalTheme = "";
    /** Overrides the theme's default foreground, "#RRGGBB". */
    public String foregroundColor = "";
    /** Overrides the theme's default background, "#RRGGBB". */
    public String backgroundColor = "";
    public String fontFamily = "";
    public float fontSize;
    /** xterm: selecting text copies it to the clipboard. */
    public Toggle copyOnSelect = Toggle.DEFAULT;
    /** Mouse button that pastes the clipboard. */
    public PasteButton pasteButton = PasteButton.DEFAULT;

    /**
     * Predefined commands of this profile or group. Commands add up: a profile offers its own commands, those of
     * its groups and the global ones.
     */
    public List<Command> commands = new ArrayList<>();

    public static final Protocol DEFAULT_PROTOCOL = Protocol.SSH;
    public static final String DEFAULT_SERIAL_LINE = "COM1";
    public static final int DEFAULT_SERIAL_SPEED = 9600;
    public static final int DEFAULT_SERIAL_DATA_BITS = 8;
    public static final StopBits DEFAULT_STOP_BITS = StopBits.ONE;
    public static final Parity DEFAULT_PARITY = Parity.NONE;
    public static final FlowControl DEFAULT_FLOW_CONTROL = FlowControl.XON_XOFF;
    public static final String DEFAULT_TERMINAL_TYPE = "xterm-256color";
    public static final String DEFAULT_CHARSET = "UTF-8";
    public static final int DEFAULT_KEEP_ALIVE = 30;

    /** The password to type at sudo prompts. */
    /** The keep-alive interval in seconds, with the default applied; 0 = off. */
    public int effectiveKeepAlive() {
        return keepAliveSeconds == null ? DEFAULT_KEEP_ALIVE : Math.max(0, keepAliveSeconds);
    }

    /** The anti-idle delay in seconds; 0 = off. */
    public int effectiveAntiIdleSeconds() {
        return antiIdleSeconds == null ? 0 : Math.max(0, antiIdleSeconds);
    }

    /** The text anti-idle sends, escapes decoded; a NUL character when none is set. */
    public String effectiveAntiIdleText() {
        return antiIdleText == null || antiIdleText.isEmpty() ? "\0" : unescape(antiIdleText);
    }

    /**
     * Decodes the escapes \r \n \t \0 \e (Escape) \\ and \xHH (a character by its hexadecimal code). Other
     * characters, and unknown escapes, are kept as they are.
     */
    public static String unescape(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '\\' || i + 1 >= s.length()) {
                sb.append(c);
                continue;
            }
            char n = s.charAt(++i);
            switch (n) {
                case 'r' -> sb.append('\r');
                case 'n' -> sb.append('\n');
                case 't' -> sb.append('\t');
                case '0' -> sb.append('\0');
                case 'e' -> sb.append('\u001B');
                case '\\' -> sb.append('\\');
                case 'x' -> {
                    String hex = s.substring(i + 1, Math.min(s.length(), i + 3));
                    if (hex.matches("[0-9A-Fa-f]{2}")) {
                        sb.append((char) Integer.parseInt(hex, 16));
                        i += 2;
                    } else {
                        sb.append(c).append(n);
                    }
                }
                default -> sb.append(c).append(n);
            }
        }
        return sb.toString();
    }

    public String effectiveSudoPassword() {
        return sudoPassword != null && !sudoPassword.isEmpty() ? sudoPassword : password == null ? "" : password;
    }

    @Override
    public String toString() {
        return name;
    }

    // ================================================================================================================

    public enum Protocol {
        SSH("SSH", "-ssh", "ssh", 22),
        SSH_CONNECTION("Bare ssh-connection", "-ssh-connection", "ssh-connection", 22),
        TELNET("Telnet", "-telnet", "telnet", 23),
        RLOGIN("Rlogin", "-rlogin", "rlogin", 513),
        SUPDUP("SUPDUP", "-supdup", "supdup", 95),
        RAW("Raw", "-raw", "raw", 0),
        SERIAL("Serial", "-serial", "serial", 0);

        public final String label;
        public final String option;
        public final String registryName;
        public final int defaultPort;

        Protocol(String label, String option, String registryName, int defaultPort) {
            this.label = label;
            this.option = option;
            this.registryName = registryName;
            this.defaultPort = defaultPort;
        }

        public boolean isSsh() {
            return this == SSH || this == SSH_CONNECTION;
        }

        public static Protocol fromRegistry(String value) {
            for (Protocol p : values()) {
                if (p.registryName.equalsIgnoreCase(value)) return p;
            }
            return SSH;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public enum RunMode {
        DEFAULT("Application default"), TERMINAL("jterm terminal tab"), PUTTY("PuTTY window");

        public final String label;

        RunMode(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /** Which mouse click pastes the clipboard in a terminal tab. */
    public enum PasteButton {
        DEFAULT("Application default"),
        MIDDLE("Middle click (xterm)"),
        RIGHT("Right click (PuTTY), Shift+right click for the menu"),
        MENU_ONLY("Context menu only");

        public final String label;

        PasteButton(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /** Tri-state option: leave it to the base session, or force it on / off. */
    public enum Toggle {
        DEFAULT("Session default"), ON("Yes"), OFF("No");

        public final String label;

        Toggle(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public enum SshVersion {
        DEFAULT("Session default"), V2("SSH-2 only"), V1("SSH-1 only (insecure)");

        public final String label;

        SshVersion(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public enum AddressFamily {
        DEFAULT("Session default"), IPV4("IPv4"), IPV6("IPv6");

        public final String label;

        AddressFamily(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /** PuTTY proxy types; registry value is PuTTY's ProxyMethod number. */
    public enum ProxyType {
        INHERIT("Session default", -1),
        NONE("None", 0),
        SOCKS4("SOCKS 4", 1),
        SOCKS5("SOCKS 5", 2),
        HTTP("HTTP CONNECT", 3),
        TELNET("Telnet", 4),
        LOCAL("Local command", 5),
        SSH_TCPIP("SSH jump host (port forwarding)", 6),
        SSH_EXEC("SSH to proxy and execute a command", 7),
        SSH_SUBSYSTEM("SSH to proxy and invoke a subsystem", 8);

        public final String label;
        public final int registryValue;

        ProxyType(String label, int registryValue) {
            this.label = label;
            this.registryValue = registryValue;
        }

        public boolean isSsh() {
            return this == SSH_TCPIP || this == SSH_EXEC || this == SSH_SUBSYSTEM;
        }

        public boolean usesCommand() {
            return this == TELNET || this == LOCAL || this == SSH_EXEC || this == SSH_SUBSYSTEM;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /** DNS name lookup at proxy end; registry values as PuTTY stores them. */
    public enum ProxyDns {
        DEFAULT("Session default", -1), NO("No", 0), AUTO("Auto", 1), YES("Yes", 2);

        public final String label;
        public final int registryValue;

        ProxyDns(String label, int registryValue) {
            this.label = label;
            this.registryValue = registryValue;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public enum StopBits {
        ONE("1", 2), ONE_AND_HALF("1.5", 3), TWO("2", 4);

        public final String label;
        /** PuTTY stores stop bits as a number of half bits. */
        public final int halfBits;

        StopBits(String label, int halfBits) {
            this.label = label;
            this.halfBits = halfBits;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public enum Parity {
        NONE("None", "n"), ODD("Odd", "o"), EVEN("Even", "e"), MARK("Mark", "m"), SPACE("Space", "s");

        public final String label;
        public final String code;

        Parity(String label, String code) {
            this.label = label;
            this.code = code;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public enum FlowControl {
        NONE("None", "N"), XON_XOFF("XON/XOFF", "X"), RTS_CTS("RTS/CTS", "R"), DSR_DTR("DSR/DTR", "D");

        public final String label;
        public final String code;

        FlowControl(String label, String code) {
            this.label = label;
            this.code = code;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /** Session logging; registry value is PuTTY's LogType. */
    public enum LogMode {
        DEFAULT("Session default", -1, null),
        NONE("None", 0, null),
        PRINTABLE("Printable output", 1, null),
        SESSION("All session output", 2, "-sessionlog"),
        SSH_PACKETS("SSH packets", 3, "-sshlog"),
        SSH_RAW("SSH packets and raw data", 4, "-sshrawlog");

        public final String label;
        public final int registryValue;
        /** Command-line option, or null when only settable through a saved session. */
        public final String option;

        LogMode(String label, int registryValue, String option) {
            this.label = label;
            this.registryValue = registryValue;
            this.option = option;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public enum LogClash {
        DEFAULT("Session default", null, Integer.MIN_VALUE),
        ASK("Ask the user", null, -1),
        OVERWRITE("Overwrite", "-logoverwrite", 1),
        APPEND("Append", "-logappend", 0);

        public final String label;
        public final String option;
        public final int registryValue;

        LogClash(String label, String option, int registryValue) {
            this.label = label;
            this.option = option;
            this.registryValue = registryValue;
        }

        @Override
        public String toString() {
            return label;
        }
    }
}
