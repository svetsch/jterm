package jterm.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A remote connection profile. Every option PuTTY supports for starting a session is represented here.
 * <p>
 * Options typed {@link Toggle} or with a {@code DEFAULT}/{@code INHERIT} value are left to the base saved
 * session (or PuTTY's "Default Settings") when not set explicitly.
 * Secrets are kept in clear in memory; the whole profile file is encrypted with the master password
 * (see {@code jterm.store.Vault}).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class Profile {

    // ---- Identity -------------------------------------------------------------------------------------------
    public String id = UUID.randomUUID().toString();
    public String name = "New profile";
    public String group = "";
    public String notes = "";
    public long lastUsed;

    // ---- Session --------------------------------------------------------------------------------------------
    public Protocol protocol = Protocol.SSH;
    public String host = "";
    /** null = protocol default (or the base session's port). */
    public Integer port;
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
    public boolean noTrivialAuth;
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
    public boolean noShell;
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
    public String serialLine = "COM1";
    public int serialSpeed = 9600;
    public int serialDataBits = 8;
    public StopBits serialStopBits = StopBits.ONE;
    public Parity serialParity = Parity.NONE;
    public FlowControl serialFlowControl = FlowControl.XON_XOFF;

    // ---- Logging and advanced --------------------------------------------------------------------------------
    public LogMode logMode = LogMode.DEFAULT;
    /** Log file name; PuTTY expands &amp;H (host), &amp;Y &amp;M &amp;D &amp;T (date/time), &amp;P (port). */
    public String logFile = "";
    public LogClash logClash = LogClash.DEFAULT;
    public String preConnectCommand = "";
    public boolean restrictAcl;
    public boolean verbose;
    /** Additional raw command-line arguments, appended as-is (double quotes group words). */
    public String extraArgs = "";

    // ---- Built-in terminal -----------------------------------------------------------------------------------
    public String terminalType = "xterm-256color";
    public String charset = "UTF-8";
    /** SSH keep-alive interval in seconds, 0 = off. */
    public int keepAliveSeconds = 30;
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

    /** Predefined commands of this profile (global ones are kept in the vault). */
    public List<Command> commands = new ArrayList<>();

    /** The password to type at sudo prompts. */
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
