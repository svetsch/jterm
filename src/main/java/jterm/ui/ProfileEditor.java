package jterm.ui;

import javafx.beans.Observable;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ColorPicker;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.PasswordField;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import jterm.model.Command;
import jterm.model.Profile;
import jterm.model.Profile.AddressFamily;
import jterm.model.Profile.FlowControl;
import jterm.model.Profile.LogClash;
import jterm.model.Profile.LogMode;
import jterm.model.Profile.Parity;
import jterm.model.Profile.Protocol;
import jterm.model.Profile.ProxyDns;
import jterm.model.Profile.ProxyType;
import jterm.model.Profile.SshVersion;
import jterm.model.Profile.StopBits;
import jterm.model.Profile.Toggle;
import jterm.model.TerminalTheme;
import jterm.model.Tunnel;
import jterm.model.UserAccount;
import jterm.store.AppSettings;
import jterm.store.Inheritance;
import jterm.store.Json;
import jterm.store.ProfileStore;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Tabbed editor for one profile or profile group. Works on a copy; {@link #read()} returns the edited profile.
 * <p>
 * Options left unset are inherited from the groups (see {@link Inheritance}): empty fields show the inherited
 * value as their prompt, and the "default" entry of a list shows "Inherited: ...".
 */
public class ProfileEditor {

    private static final Profile NO_JUMP = sentinel("(none: use the proxy host field)");
    private static final Profile TOP_LEVEL = sentinel("(top level)");
    private static final UserAccount NO_USER = new UserAccount();

    static {
        NO_USER.id = "";
        NO_USER.name = "(none: credentials set here)";
    }

    private final ProfileStore store;
    private final AppSettings appSettings;
    private final Supplier<Window> owner;
    private final TabPane tabs = new TabPane();
    private final List<Runnable> listeners = new ArrayList<>();
    /** Re-render prompts and "Inherited: ..." labels after {@link #hints} changed. */
    private final List<Runnable> hintUpdaters = new ArrayList<>();
    private final List<ToggleButton> revealButtons = new ArrayList<>();
    private boolean loading;
    private boolean previewing;
    private boolean groupMode;
    private Profile original = new Profile();
    /** What the edited profile inherits, see {@link ProfileStore#inherited(Profile)}. */
    private Profile hints = new Profile();
    /** User selected by the groups (the edited profile's own choice left out). */
    private String inheritedUserId;
    private Runnable manageUsers = () -> {
    };
    private final BooleanProperty serialMode = new SimpleBooleanProperty();

    // Session
    private final TextField name = new TextField();
    private final ComboBox<Profile> group = new ComboBox<>();
    private Label groupLabel;
    private final Label groupNote = new Label("Options set in a group are the defaults of every profile and "
            + "sub-group in it. Profiles inherit every option they leave empty, and can override any of them.");
    private final ComboBox<Protocol> protocol = nullableCombo(Protocol.values());
    private final TextField host = new TextField();
    private final TextField port = new TextField();
    private final ComboBox<UserAccount> user = new ComboBox<>();
    private final TextField username = new TextField();
    private final ComboBox<String> baseSession = editableCombo();
    private final TextArea notes = new TextArea();
    // Serial
    private final TextField serialLine = new TextField();
    private final ComboBox<String> serialSpeed = editableCombo();
    private final ComboBox<Integer> serialDataBits = nullableCombo(5, 6, 7, 8, 9);
    private final ComboBox<StopBits> serialStopBits = nullableCombo(StopBits.values());
    private final ComboBox<Parity> serialParity = nullableCombo(Parity.values());
    private final ComboBox<FlowControl> serialFlow = nullableCombo(FlowControl.values());
    // Authentication
    private final PasswordField password = new PasswordField();
    private final TextField privateKey = new TextField();
    private final TextField certificate = new TextField();
    private final ComboBox<Toggle> agentAuth = toggle();
    private final ComboBox<Toggle> keyboardInteractive = toggle();
    private final ComboBox<Toggle> tisAuth = toggle();
    private final ComboBox<Toggle> gssapiAuth = toggle();
    private final ComboBox<Toggle> gssapiKex = toggle();
    private final ComboBox<Toggle> gssapiDelegation = toggle();
    private final ComboBox<Toggle> changeUsername = toggle();
    private final ComboBox<Toggle> bypassAuth = toggle();
    private final ComboBox<Toggle> noTrivialAuth = toggle();
    private final TextField authPlugin = new TextField();
    // SSH
    private final ComboBox<SshVersion> sshVersion = combo(SshVersion.values());
    private final ComboBox<AddressFamily> addressFamily = combo(AddressFamily.values());
    private final ComboBox<Toggle> compression = toggle();
    private final ComboBox<Toggle> agentForwarding = toggle();
    private final ComboBox<Toggle> x11Forwarding = toggle();
    private final ComboBox<Toggle> pty = toggle();
    private final ComboBox<Toggle> connectionSharing = toggle();
    private final ComboBox<Toggle> noShell = toggle();
    private final TextArea remoteCommand = new TextArea();
    private final TextField logicalHost = new TextField();
    private final TextArea hostKeys = new TextArea();
    private final ObservableList<Tunnel> tunnels = FXCollections.observableArrayList();
    private final TableView<Tunnel> tunnelTable = new TableView<>(tunnels);
    private final Label tunnelPlaceholder = new Label("No port forwarding");
    // Proxy
    private final ComboBox<ProxyType> proxyType = combo(ProxyType.values());
    private final ComboBox<Profile> jumpProfile = new ComboBox<>();
    private final TextField proxyHost = new TextField();
    private final TextField proxyPort = new TextField();
    private final TextField proxyUsername = new TextField();
    private final PasswordField proxyPassword = new PasswordField();
    private final TextArea proxyCommand = new TextArea();
    private final ComboBox<ProxyDns> proxyDns = combo(ProxyDns.values());
    private final ComboBox<Toggle> proxyLocalhost = toggle();
    private final TextField proxyExcludes = new TextField();
    // Logging / advanced
    private final ComboBox<LogMode> logMode = combo(LogMode.values());
    private final TextField logFile = new TextField();
    private final ComboBox<LogClash> logClash = combo(LogClash.values());
    private final TextField preConnect = new TextField();
    private final ComboBox<Toggle> restrictAcl = toggle();
    private final ComboBox<Toggle> verbose = toggle();
    private final TextField extraArgs = new TextField();
    // Terminal & commands
    private final ComboBox<Profile.RunMode> runMode = combo(Profile.RunMode.values());
    private final PasswordField sudoPassword = new PasswordField();
    private final ComboBox<String> terminalType = editableCombo();
    private final ComboBox<String> charset = editableCombo();
    private final TextField keepAlive = new TextField();
    private final TextField antiIdle = new TextField();
    private final TextField antiIdleText = new TextField();
    private final CommandListEditor commands = new CommandListEditor();
    private final Label inheritedCommands = new Label();
    // Appearance
    private final ComboBox<String> theme = new ComboBox<>();
    private final CheckBox overrideFg = new CheckBox("Override");
    private final ColorPicker foreground = new ColorPicker();
    private final CheckBox overrideBg = new CheckBox("Override");
    private final ColorPicker background = new ColorPicker();
    private final ComboBox<String> fontFamily = editableCombo();
    private final TextField fontSize = new TextField();
    private final ThemePreview themePreview = new ThemePreview();
    private final ComboBox<Toggle> copyOnSelect = toggle();
    private final ComboBox<Profile.PasteButton> pasteButton = combo(Profile.PasteButton.values());

    private Tab authTab;
    private Tab sshTab;

    public ProfileEditor(Supplier<Window> owner, AppSettings appSettings, ProfileStore store) {
        this.owner = owner;
        this.appSettings = appSettings;
        this.store = store;
        serialSpeed.getItems().addAll("300", "1200", "2400", "4800", "9600", "19200", "38400", "57600", "115200",
                "230400", "460800", "921600");
        notes.setPrefRowCount(4);
        notes.setWrapText(true);
        remoteCommand.setPrefRowCount(3);
        hostKeys.setPrefRowCount(3);
        proxyCommand.setPrefRowCount(2);
        for (ComboBox<?> c : List.of(jumpProfile, group, user)) c.setMaxWidth(Double.MAX_VALUE);
        group.setCellFactory(lv -> new GroupCell());
        group.setButtonCell(new GroupCell());
        port.setPrefColumnCount(6);
        proxyPort.setPrefColumnCount(6);
        keepAlive.setPrefColumnCount(6);
        antiIdle.setPrefColumnCount(6);
        antiIdleText.setPrefColumnCount(14);
        fontSize.setPrefColumnCount(6);
        groupNote.getStyleClass().add("help-text");
        groupNote.setWrapText(true);
        inheritedCommands.getStyleClass().add("help-text");
        inheritedCommands.setWrapText(true);

        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabs.getTabs().addAll(
                new Tab("Session", sessionTab()),
                authTab = new Tab("Authentication", authTab()),
                sshTab = new Tab("SSH", sshTab()),
                new Tab("Proxy / jump host", proxyTab()),
                new Tab("Terminal & commands", terminalTab()),
                new Tab("Logging & advanced", advancedTab()));
        inheritanceHints();

        for (ComboBox<?> c : List.of(protocol, proxyType, jumpProfile, logMode)) {
            c.valueProperty().addListener((o, a, b) -> updateEnablement());
        }
        for (ComboBox<?> c : List.of(group, user)) {
            c.valueProperty().addListener((o, a, b) -> {
                if (!loading) recomputeHints();
            });
        }
        observeAll();
    }

    public Node node() {
        return tabs;
    }

    public void onChange(Runnable r) {
        listeners.add(r);
    }

    /** Called by the "Users..." button. */
    public void onManageUsers(Runnable r) {
        manageUsers = r;
    }

    public boolean isGroupMode() {
        return groupMode;
    }

    // ================================================================================================================
    // Layout

    private Node sessionTab() {
        Form f = new Form();
        f.full(groupNote);
        groupNote.managedProperty().bind(groupNote.visibleProperty());
        f.section("Profile");
        f.row("Name", name);
        groupLabel = f.row("Group", group, "Every option left empty is inherited from this group and its parents.");
        f.section("Connection");
        f.row("Connection type", protocol);
        f.row("Host name / IP", host);
        f.row("Port", Form.hbox(port), "Leave empty for the protocol's (or base session's) default port.");
        Button users = new Button("Users...");
        users.setOnAction(e -> manageUsers.run());
        users.setMinWidth(javafx.scene.control.Control.USE_PREF_SIZE);
        HBox userBox = new HBox(6, user, users);
        HBox.setHgrow(user, Priority.ALWAYS);
        f.row("Saved user", userBox, "Supplies the user name, passwords, key and certificate. Credentials set "
                + "in this profile override the user's.");
        f.row("User name", username);
        f.row("Base PuTTY session", baseSession,
                "Saved PuTTY session loaded first (-load): colours, fonts, terminal, keyboard... Every option set "
                        + "in this profile overrides it.");
        Node serialHeader = f.section("Serial line");
        serialHeader.visibleProperty().bind(serialMode);
        f.row("Serial line", serialLine);
        f.row("Speed (baud)", serialSpeed);
        f.row("Data bits", serialDataBits);
        f.row("Stop bits", serialStopBits);
        f.row("Parity", serialParity);
        f.row("Flow control", serialFlow);
        f.section("Notes");
        f.full(notes);
        for (Node n : List.of(serialLine, serialSpeed, serialDataBits, serialStopBits, serialParity, serialFlow)) {
            n.visibleProperty().bind(serialMode);
        }
        return f.scrollable();
    }

    private Node authTab() {
        Form f = new Form();
        f.section("Credentials");
        Button clearPw = new Button("Clear");
        clearPw.setOnAction(e -> password.clear());
        f.row("Password", Form.hbox(PasswordReveal.wrap(password, revealButtons), clearPw),
                "Kept in the encrypted profile vault. PuTTY gets it through a temporary -pwfile deleted after a few "
                        + "seconds. Leave empty to be prompted.");
        f.row("Private key file", fileField(privateKey, "PuTTY private key", "*.ppk"),
                "PuTTY .ppk key (-i). With Pageant you can give the public key to choose a specific key.");
        f.row("Certificate", fileField(certificate, "Certificate", "*.pub", "*.*"),
                "Signed certificate presented with the key (-cert).");
        f.section("Authentication methods");
        f.row("Pageant (agent)", agentAuth, "-agent / -noagent");
        f.row("Keyboard-interactive", keyboardInteractive, "One-time passwords, 2FA prompts, PAM.");
        f.row("TIS / CryptoCard (SSH-1)", tisAuth);
        f.row("GSSAPI authentication", gssapiAuth, "Kerberos single sign-on.");
        f.row("GSSAPI key exchange", gssapiKex);
        f.row("GSSAPI credential delegation", gssapiDelegation);
        f.row("Allow username changes", changeUsername);
        f.row("Bypass authentication", bypassAuth, "Only for servers that need no authentication at all.");
        f.row("No trivial authentication", noTrivialAuth,
                "Yes: disconnect if authentication succeeds trivially (-no-trivial-auth).");
        f.row("Authentication plugin", authPlugin);
        f.note("Settings marked \"Session default\" come from the base PuTTY session. Keyboard-interactive, TIS, "
                + "GSSAPI, username changes, bypass and plugin are not PuTTY command-line options: jterm writes "
                + "them into a generated saved session when they are set.");
        return f.scrollable();
    }

    private Node sshTab() {
        Form f = new Form();
        f.section("Protocol");
        f.row("SSH protocol version", sshVersion);
        f.row("Address family", addressFamily);
        f.row("Compression", compression);
        f.row("Connection sharing", connectionSharing);
        f.section("Session");
        f.row("Allocate a terminal (pty)", pty);
        f.row("No shell (-N)", noShell, "Yes: don't start a shell or command at all.");
        f.row("Remote command", remoteCommand);
        f.section("Forwarding");
        f.row("Agent forwarding", agentForwarding);
        f.row("X11 forwarding", x11Forwarding);
        f.row("Tunnels", tunnelEditor(), "Tunnels set here replace the inherited ones.");
        f.section("Host keys");
        f.row("Logical host name", logicalHost, "Host name used for host key checking (-loghost).");
        f.row("Accepted host keys", hostKeys, "Manually trusted host key fingerprints (-hostkey).");
        return f.scrollable();
    }

    private Node tunnelEditor() {
        TableColumn<Tunnel, String> type = new TableColumn<>("Type");
        type.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().type.label));
        TableColumn<Tunnel, String> listen = new TableColumn<>("Listen");
        listen.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().listenSpec()));
        TableColumn<Tunnel, String> dest = new TableColumn<>("Destination");
        dest.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().destinationSpec()));
        tunnelTable.getColumns().addAll(List.of(type, listen, dest));
        tunnelTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        tunnelTable.setPrefHeight(130);
        tunnelPlaceholder.setWrapText(true);
        tunnelTable.setPlaceholder(tunnelPlaceholder);

        ComboBox<Tunnel.Type> tType = combo(Tunnel.Type.values());
        TextField tListenAddr = new TextField();
        tListenAddr.setPromptText("listen IP (opt.)");
        tListenAddr.setPrefColumnCount(8);
        TextField tListenPort = new TextField();
        tListenPort.setPromptText("port");
        tListenPort.setPrefColumnCount(5);
        TextField tDestHost = new TextField();
        tDestHost.setPromptText("destination host");
        TextField tDestPort = new TextField();
        tDestPort.setPromptText("port");
        tDestPort.setPrefColumnCount(5);
        tDestHost.disableProperty().bind(tType.valueProperty().isEqualTo(Tunnel.Type.DYNAMIC));
        tDestPort.disableProperty().bind(tType.valueProperty().isEqualTo(Tunnel.Type.DYNAMIC));
        Button add = new Button("Add");
        add.setOnAction(e -> {
            Integer lp = parsePort(tListenPort.getText());
            boolean dyn = tType.getValue() == Tunnel.Type.DYNAMIC;
            Integer dp = dyn ? Integer.valueOf(0) : parsePort(tDestPort.getText());
            markError(tListenPort, lp == null);
            markError(tDestPort, dp == null);
            markError(tDestHost, !dyn && tDestHost.getText().isBlank());
            if (lp == null || dp == null || (!dyn && tDestHost.getText().isBlank())) return;
            tunnels.add(new Tunnel(tType.getValue(), tListenAddr.getText().trim(), lp,
                    dyn ? "" : tDestHost.getText().trim(), dp));
            tListenAddr.clear();
            tListenPort.clear();
            tDestHost.clear();
            tDestPort.clear();
        });
        Button remove = new Button("Remove");
        remove.disableProperty().bind(tunnelTable.getSelectionModel().selectedItemProperty().isNull());
        remove.setOnAction(e -> tunnels.removeAll(tunnelTable.getSelectionModel().getSelectedItems()));
        HBox form = new HBox(6, tType, tListenAddr, tListenPort, tDestHost, tDestPort, add, remove);
        HBox.setHgrow(tDestHost, Priority.ALWAYS);
        return new VBox(6, tunnelTable, form);
    }

    private Node proxyTab() {
        Form f = new Form();
        f.section("Proxy");
        f.row("Proxy type", proxyType);
        f.row("Jump host profile", jumpProfile,
                "Another profile used as SSH jump host. It is written as a generated PuTTY session and can itself "
                        + "use a jump host (multi-hop). PuTTY prompts for the jump host password.");
        f.row("Proxy host", proxyHost);
        f.row("Proxy port", Form.hbox(proxyPort));
        f.row("Proxy user name", proxyUsername);
        f.row("Proxy password", Form.hbox(PasswordReveal.wrap(proxyPassword, revealButtons)),
                "PuTTY reads it only from a saved session: it is written in clear text into the generated PuTTY "
                        + "session. Leave empty to be prompted.");
        f.row("Command", proxyCommand,
                "Telnet proxy command, local proxy command, or remote command / subsystem for SSH proxies. "
                        + "%host, %port, %user, %pass, %proxyhost, %proxyport are substituted; \\\\ for a backslash.");
        f.section("Options");
        f.row("DNS lookup at proxy end", proxyDns);
        f.row("Proxy local connections", proxyLocalhost);
        f.row("Exclude hosts", proxyExcludes);
        f.note("Proxy settings are written into a generated PuTTY saved session (PuTTY has no command-line options "
                + "for them). \"Session default\" keeps the base session's proxy.");
        return f.scrollable();
    }

    private Node terminalTab() {
        Form f = new Form();
        f.section("Opening");
        f.row("Open in", runMode, "\"Application default\" follows Settings. SUPDUP and bare ssh-connection always "
                + "use PuTTY.");
        f.section("Appearance");
        theme.getItems().add("");
        TerminalTheme.BUILT_IN.forEach(t -> theme.getItems().add(t.name()));
        theme.setMaxWidth(Double.MAX_VALUE);
        f.row("Colour scheme", theme);
        foreground.disableProperty().bind(overrideFg.selectedProperty().not());
        background.disableProperty().bind(overrideBg.selectedProperty().not());
        f.row("Text colour", new HBox(8, overrideFg, foreground));
        f.row("Background", new HBox(8, overrideBg, background));
        fontFamily.getItems().add("");
        fontFamily.getItems().addAll(monospaceFamilies());
        f.row("Font", fontFamily);
        f.row("Font size", Form.hbox(fontSize), "Changes apply to newly opened tabs and reconnections.");
        f.row("Preview", themePreview);
        f.section("Mouse and clipboard");
        f.row("Copy on select", copyOnSelect,
                "Yes = xterm style: selecting text (drag, double / triple click) copies it to the clipboard.");
        f.row("Paste with", pasteButton,
                "When a program uses the mouse (vim, htop...), hold Shift to select or paste.");
        f.section("Built-in terminal");
        terminalType.getItems().addAll("xterm-256color", "xterm", "vt100", "vt220", "linux", "ansi");
        f.row("Terminal type", terminalType);
        charset.getItems().addAll("UTF-8", "ISO-8859-1", "ISO-8859-15", "windows-1252", "IBM437");
        f.row("Character set", charset);
        f.section("Keep the connection open");
        f.row("Keep-alive (s)", Form.hbox(keepAlive), "Seconds between keep-alive packets, so that firewalls and "
                + "routers do not drop an idle connection: SSH keep-alive messages, Telnet NOP, TCP keep-alive for "
                + "Rlogin and Raw. Also used in PuTTY mode when set here or in a group. 0 = off.");
        f.row("Send when idle after (s)", Form.hbox(antiIdle), "For servers that log idle sessions out: after this "
                + "many seconds without typing, the terminal sends the text below. Empty or 0 = off.");
        f.row("Text sent when idle", Form.hbox(antiIdleText), "Typed into whatever runs in the terminal. Escapes: "
                + "\\r (Enter), \\n, \\t, \\0 (NUL), \\e (Esc), \\xHH. Empty = a NUL character, ignored by "
                + "shells. A shell's TMOUT is only reset by a whole command line, such as \\r.");
        f.section("Predefined commands");
        Button clearSudo = new Button("Clear");
        clearSudo.setOnAction(e -> sudoPassword.clear());
        f.row("sudo password", Form.hbox(PasswordReveal.wrap(sudoPassword, revealButtons), clearSudo),
                "Typed automatically when a command marked \"auto password\" meets a password prompt. "
                        + "Global commands are edited in Tools > Global commands.");
        f.full(commands.node());
        f.full(inheritedCommands);
        commands.onChange(this::fireChange);
        return f.scrollable();
    }

    private Node advancedTab() {
        Form f = new Form();
        f.section("Session logging");
        f.row("Log", logMode);
        f.row("Log file", fileField(logFile, "Log file", "*.log", "*.*"),
                "&H host, &P port, &Y &M &D date, &T time.");
        f.row("If the log file exists", logClash);
        f.section("Advanced");
        f.row("Pre-connect command", preConnect, "Local command run before connecting (-preconnectcommand).");
        f.row("Restrict process ACL", restrictAcl, "-restrict-acl");
        f.row("Verbose messages", verbose, "-v");
        f.row("Extra arguments", extraArgs);
        return f.scrollable();
    }

    private Node fileField(TextField field, String description, String... extensions) {
        Button browse = new Button("Browse...");
        browse.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            fc.getExtensionFilters().add(new FileChooser.ExtensionFilter(description, extensions));
            fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("All files", "*.*"));
            File current = field.getText().isBlank() ? null : new File(field.getText().trim());
            if (current != null && current.getParentFile() != null && current.getParentFile().isDirectory()) {
                fc.setInitialDirectory(current.getParentFile());
            }
            File chosen = field == logFile ? fc.showSaveDialog(owner.get()) : fc.showOpenDialog(owner.get());
            if (chosen != null) field.setText(chosen.getAbsolutePath());
        });
        HBox box = new HBox(6, field, browse);
        HBox.setHgrow(field, Priority.ALWAYS);
        // the row's visibility follows the field
        box.visibleProperty().bind(field.visibleProperty());
        return box;
    }

    // ================================================================================================================
    // Inheritance hints

    /** Registers, for every option, how its unset state shows what it inherits. */
    private void inheritanceHints() {
        // text fields: the prompt shows the inherited value, or what an empty field means
        text(host, "", h -> h.host, false);
        text(port, "default", h -> h.port, false);
        text(username, "", h -> h.username, true);
        comboPrompt(baseSession, "(none)", h -> h.baseSession);
        text(serialLine, Profile.DEFAULT_SERIAL_LINE + " (default)", h -> h.serialLine, false);
        comboPrompt(serialSpeed, Profile.DEFAULT_SERIAL_SPEED + " (default)", h -> h.serialSpeed);
        secret(password, "", h -> h.password);
        text(privateKey, "", h -> h.privateKeyFile, true);
        text(certificate, "", h -> h.certificateFile, true);
        text(authPlugin, "command line of an authentication plugin", h -> h.authPlugin, false);
        text(remoteCommand, "command to run instead of a shell", h -> h.remoteCommand, false);
        text(logicalHost, "host[:port]", h -> h.logicalHost, false);
        text(hostKeys, "SHA256:... (one fingerprint per line)", h -> h.hostKeys, false);
        text(proxyHost, "host name, IP or PuTTY saved session name", h -> h.proxyHost, false);
        text(proxyPort, "default", h -> h.proxyPort, false);
        text(proxyUsername, "", h -> h.proxyUsername, false);
        secret(proxyPassword, "", h -> h.proxyPassword);
        text(proxyCommand, "connect %host %port\\n", h -> h.proxyCommand, false);
        text(proxyExcludes, "e.g. 10.0.0.0/8, *.example.com", h -> h.proxyExcludes, false);
        text(logFile, "e.g. C:\\logs\\&H-&Y&M&D-&T.log", h -> h.logFile, false);
        text(preConnect, "", h -> h.preConnectCommand, false);
        text(extraArgs, "additional putty.exe arguments, \"quoted\" when containing spaces", h -> h.extraArgs, false);
        secret(sudoPassword, "empty = use the login password", h -> h.sudoPassword);
        comboPrompt(terminalType, Profile.DEFAULT_TERMINAL_TYPE + " (default)", h -> h.terminalType);
        comboPrompt(charset, Profile.DEFAULT_CHARSET + " (default)", h -> h.charset);
        text(keepAlive, Profile.DEFAULT_KEEP_ALIVE + " (default)", h -> h.keepAliveSeconds, false);
        text(antiIdle, "off (default)", h -> h.antiIdleSeconds, false);
        text(antiIdleText, "\\0 (default)", h -> h.antiIdleText, false);
        comboPrompt(fontFamily, "application default", h -> h.fontFamily);
        text(fontSize, "application default", h -> h.fontSize, false);

        // lists: the "unset" entry shows the inherited value
        inherit(protocol, null, h -> h.protocol, "Default (" + Profile.DEFAULT_PROTOCOL + ")");
        inherit(serialDataBits, null, h -> h.serialDataBits, "Default (" + Profile.DEFAULT_SERIAL_DATA_BITS + ")");
        inherit(serialStopBits, null, h -> h.serialStopBits, "Default (" + Profile.DEFAULT_STOP_BITS + ")");
        inherit(serialParity, null, h -> h.serialParity, "Default (" + Profile.DEFAULT_PARITY + ")");
        inherit(serialFlow, null, h -> h.serialFlowControl, "Default (" + Profile.DEFAULT_FLOW_CONTROL + ")");
        inherit(agentAuth, Toggle.DEFAULT, h -> h.agentAuth, Toggle.DEFAULT.label);
        inherit(keyboardInteractive, Toggle.DEFAULT, h -> h.keyboardInteractive, Toggle.DEFAULT.label);
        inherit(tisAuth, Toggle.DEFAULT, h -> h.tisAuth, Toggle.DEFAULT.label);
        inherit(gssapiAuth, Toggle.DEFAULT, h -> h.gssapiAuth, Toggle.DEFAULT.label);
        inherit(gssapiKex, Toggle.DEFAULT, h -> h.gssapiKex, Toggle.DEFAULT.label);
        inherit(gssapiDelegation, Toggle.DEFAULT, h -> h.gssapiDelegation, Toggle.DEFAULT.label);
        inherit(changeUsername, Toggle.DEFAULT, h -> h.changeUsername, Toggle.DEFAULT.label);
        inherit(bypassAuth, Toggle.DEFAULT, h -> h.bypassAuth, Toggle.DEFAULT.label);
        inherit(noTrivialAuth, Toggle.DEFAULT, h -> h.noTrivialAuth, "No (default)");
        inherit(sshVersion, SshVersion.DEFAULT, h -> h.sshVersion, SshVersion.DEFAULT.label);
        inherit(addressFamily, AddressFamily.DEFAULT, h -> h.addressFamily, AddressFamily.DEFAULT.label);
        inherit(compression, Toggle.DEFAULT, h -> h.compression, Toggle.DEFAULT.label);
        inherit(agentForwarding, Toggle.DEFAULT, h -> h.agentForwarding, Toggle.DEFAULT.label);
        inherit(x11Forwarding, Toggle.DEFAULT, h -> h.x11Forwarding, Toggle.DEFAULT.label);
        inherit(pty, Toggle.DEFAULT, h -> h.pty, Toggle.DEFAULT.label);
        inherit(connectionSharing, Toggle.DEFAULT, h -> h.connectionSharing, Toggle.DEFAULT.label);
        inherit(noShell, Toggle.DEFAULT, h -> h.noShell, "No (default)");
        inherit(proxyType, ProxyType.INHERIT, h -> h.proxyType, ProxyType.INHERIT.label);
        inherit(proxyDns, ProxyDns.DEFAULT, h -> h.proxyDns, ProxyDns.DEFAULT.label);
        inherit(proxyLocalhost, Toggle.DEFAULT, h -> h.proxyLocalhost, Toggle.DEFAULT.label);
        inherit(logMode, LogMode.DEFAULT, h -> h.logMode, LogMode.DEFAULT.label);
        inherit(logClash, LogClash.DEFAULT, h -> h.logClash, LogClash.DEFAULT.label);
        inherit(restrictAcl, Toggle.DEFAULT, h -> h.restrictAcl, "No (default)");
        inherit(verbose, Toggle.DEFAULT, h -> h.verbose, "No (default)");
        inherit(runMode, Profile.RunMode.DEFAULT, h -> h.runMode, Profile.RunMode.DEFAULT.label);
        inherit(copyOnSelect, Toggle.DEFAULT, h -> h.copyOnSelect,
                () -> "Application default (" + (appSettings.copyOnSelect ? "Yes" : "No") + ")");
        inherit(pasteButton, Profile.PasteButton.DEFAULT, h -> h.pasteButton, Profile.PasteButton.DEFAULT.label);
        inherit(theme, "", h -> h.terminalTheme, () -> "Application default (" + appSettings.terminalTheme + ")");
        inherit(jumpProfile, NO_JUMP, h -> store.find(h.jumpProfileId).map(p -> p.name).orElse(null),
                NO_JUMP.name);
        inherit(user, NO_USER, h -> store.findUser(inheritedUserId).map(u -> u.name).orElse(null), NO_USER.name);

        hintUpdaters.add(() -> tunnelPlaceholder.setText(hints.tunnels == null || hints.tunnels.isEmpty()
                ? "No port forwarding"
                : "Inherited: " + String.join(", ", hints.tunnels.stream()
                .map(t -> t.type.label + " " + t.listenSpec() + (t.type == Tunnel.Type.DYNAMIC ? "" : " → " + t.destinationSpec()))
                .toList())));
    }

    private void text(TextInputControl field, String fallback, Function<Profile, Object> inherited, boolean credential) {
        hintUpdaters.add(() -> field.setPromptText(prompt(inherited.apply(hints), fallback, false, credential)));
    }

    private void secret(TextInputControl field, String fallback, Function<Profile, Object> inherited) {
        hintUpdaters.add(() -> field.setPromptText(prompt(inherited.apply(hints), fallback, true, true)));
    }

    private void comboPrompt(ComboBox<String> c, String fallback, Function<Profile, Object> inherited) {
        hintUpdaters.add(() -> c.setPromptText(prompt(inherited.apply(hints), fallback, false, false)));
    }

    private String prompt(Object inherited, String fallback, boolean secret, boolean credential) {
        if (Inheritance.isUnset(inherited)) return fallback;
        String shown = secret ? "(hidden)" : display(inherited);
        UserAccount u = credential ? selectedUser() : null;
        return (u != null ? "from user " + u.name : "inherited") + ": " + shown;
    }

    /** Shows the combo's unset entry as what it inherits ("Inherited: Yes"), or as its own label otherwise. */
    private <T> void inherit(ComboBox<T> c, T unset, Function<Profile, Object> inherited, String unsetLabel) {
        inherit(c, unset, inherited, () -> unsetLabel);
    }

    private <T> void inherit(ComboBox<T> c, T unset, Function<Profile, Object> inherited, Supplier<String> unsetLabel) {
        Runnable refresh = () -> {
            c.setCellFactory(lv -> new HintCell<>(unset, inherited, unsetLabel, false));
            c.setButtonCell(new HintCell<>(unset, inherited, unsetLabel, true));
        };
        refresh.run();
        hintUpdaters.add(refresh);
    }

    private class HintCell<T> extends ListCell<T> {
        private final T unset;
        private final Function<Profile, Object> inherited;
        private final Supplier<String> unsetLabel;
        private final boolean button;

        HintCell(T unset, Function<Profile, Object> inherited, Supplier<String> unsetLabel, boolean button) {
            this.unset = unset;
            this.inherited = inherited;
            this.unsetLabel = unsetLabel;
            this.button = button;
        }

        @Override
        protected void updateItem(T item, boolean empty) {
            super.updateItem(item, empty);
            if (empty && !(button && unset == null)) {
                setText(null);
            } else if (Objects.equals(item, unset)) {
                Object v = inherited.apply(hints);
                setText(Inheritance.isUnset(v) ? unsetLabel.get() : "Inherited: " + display(v));
            } else {
                setText(display(item));
            }
        }
    }

    private static String display(Object v) {
        if (v instanceof Boolean b) return b ? "Yes" : "No";
        if (v instanceof Float f) return f == Math.rint(f) ? String.valueOf(Math.round(f)) : f.toString();
        if (v instanceof Collection<?> c) return String.join(", ", c.stream().map(String::valueOf).toList());
        if (v instanceof Profile p) return profileLabel(p);
        return String.valueOf(v);
    }

    private static String profileLabel(Profile p) {
        if (p == NO_JUMP || p == TOP_LEVEL) return p.name;
        String target = p.username == null || p.username.isBlank() ? nz(p.host) : p.username + "@" + nz(p.host);
        return p.name + (target.isBlank() ? "" : "  (" + target + ")");
    }

    private void recomputeHints() {
        Profile node = read();
        hints = store.inherited(node);
        Profile withoutUser = Json.copy(node, Profile.class);
        withoutUser.userId = null;
        inheritedUserId = store.inherited(withoutUser).userId;
        List<Command> fromGroups = store.inheritedCommands(node);
        inheritedCommands.setText(fromGroups.isEmpty()
                ? "Terminal tabs also offer the global commands."
                : "Terminal tabs also offer the commands of the groups (" + String.join(", ",
                fromGroups.stream().map(Command::toString).toList()) + ") and the global commands.");
        hintUpdaters.forEach(Runnable::run);
        updateEnablement();
        updatePreview();
    }

    // ================================================================================================================
    // Enablement

    private <T> T effective(T own, T inherited, T unset) {
        return !Objects.equals(own, unset) ? own : inherited;
    }

    private void updateEnablement() {
        Protocol p = effective(protocol.getValue(), hints.protocol, null);
        if (p == null) p = Profile.DEFAULT_PROTOCOL;
        boolean ssh = p.isSsh();
        boolean serial = p == Protocol.SERIAL;
        serialMode.set(serial);
        authTab.setDisable(!(ssh || p == Protocol.TELNET || p == Protocol.RLOGIN));
        sshTab.setDisable(!ssh);
        host.setDisable(serial);
        port.setDisable(serial);
        username.setDisable(serial);

        ProxyType pt = effective(proxyType.getValue(), hints.proxyType, ProxyType.INHERIT);
        boolean proxy = pt != null && pt != ProxyType.INHERIT && pt != ProxyType.NONE;
        boolean sshProxy = pt != null && pt.isSsh();
        Profile j = jumpProfile.getValue();
        boolean jump = sshProxy && ((j != null && j != NO_JUMP) || hints.jumpProfileId != null);
        jumpProfile.setDisable(!sshProxy);
        proxyHost.setDisable(!proxy || jump || pt == ProxyType.LOCAL);
        proxyPort.setDisable(!proxy || jump || pt == ProxyType.LOCAL);
        proxyUsername.setDisable(!proxy || jump || pt == ProxyType.LOCAL);
        proxyPassword.setDisable(!proxy || jump || pt == ProxyType.LOCAL);
        proxyCommand.setDisable(pt == null || !pt.usesCommand());

        LogMode lm = effective(logMode.getValue(), hints.logMode, LogMode.DEFAULT);
        logFile.setDisable(lm == null || lm == LogMode.DEFAULT || lm == LogMode.NONE);
    }

    // ================================================================================================================
    // Data

    /** Base PuTTY sessions offered in the Session tab. */
    public void setPuttySessions(List<String> puttySessions) {
        boolean was = loading;
        loading = true;
        try {
            String b = baseSession.getEditor().getText();
            baseSession.getItems().setAll(puttySessions);
            baseSession.getEditor().setText(b);
        } finally {
            loading = was;
        }
    }

    /** Reloads the groups, users and jump hosts offered, keeping the current choices when they still exist. */
    public void refreshChoices() {
        loading = true;
        try {
            fillChoices(id(group.getValue()), id(jumpProfile.getValue()),
                    user.getValue() == null || user.getValue() == NO_USER ? null : user.getValue().id);
        } finally {
            loading = false;
        }
        recomputeHints();
        fireChange();
    }

    private void fillChoices(String groupId, String jumpId, String userId) {
        List<Profile> groups = new ArrayList<>();
        groups.add(TOP_LEVEL);
        Set<String> excluded = new HashSet<>();
        if (groupMode) {
            excluded.add(original.id);
            excluded.addAll(store.descendantGroupIds(original.id));
        }
        store.groups().stream().filter(g -> !excluded.contains(g.id))
                .sorted(Comparator.comparing(g -> store.groupPath(g.id).toLowerCase(Locale.ROOT)))
                .forEach(groups::add);
        group.getItems().setAll(groups);
        group.setValue(groups.stream().filter(g -> g.id.equals(groupId)).findFirst().orElse(TOP_LEVEL));

        List<Profile> jumps = new ArrayList<>();
        jumps.add(NO_JUMP);
        store.all().stream().filter(p -> !p.id.equals(original.id))
                .sorted((a, b) -> a.name.compareToIgnoreCase(b.name)).forEach(jumps::add);
        jumpProfile.getItems().setAll(jumps);
        jumpProfile.setValue(jumps.stream().filter(p -> p.id.equals(jumpId)).findFirst().orElse(NO_JUMP));

        List<UserAccount> users = new ArrayList<>();
        users.add(NO_USER);
        store.users().stream().sorted((a, b) -> a.name.compareToIgnoreCase(b.name)).forEach(users::add);
        user.getItems().setAll(users);
        user.setValue(users.stream().filter(u -> u.id.equals(userId)).findFirst().orElse(NO_USER));
    }

    /**
     * Shows a profile, or a group's settings.
     *
     * @param asGroup the profile is a group: "Group" becomes "Parent group" and no host is required
     */
    public void load(Profile p, boolean asGroup) {
        loading = true;
        groupMode = asGroup;
        // passwords are masked again whenever another profile is shown
        revealButtons.forEach(b -> b.setSelected(false));
        try {
            original = Json.copy(p, Profile.class);
            groupLabel.setText(asGroup ? "Parent group" : "Group");
            groupNote.setVisible(asGroup);
            fillChoices(p.groupId, p.jumpProfileId, p.userId);

            name.setText(p.name);
            protocol.setValue(p.protocol);
            host.setText(nz(p.host));
            port.setText(p.port == null ? "" : p.port.toString());
            username.setText(nz(p.username));
            setCombo(baseSession, p.baseSession);
            notes.setText(nz(p.notes));

            serialLine.setText(nz(p.serialLine));
            setCombo(serialSpeed, p.serialSpeed == null ? "" : String.valueOf(p.serialSpeed));
            serialDataBits.setValue(p.serialDataBits);
            serialStopBits.setValue(p.serialStopBits);
            serialParity.setValue(p.serialParity);
            serialFlow.setValue(p.serialFlowControl);

            password.setText(nz(p.password));
            privateKey.setText(nz(p.privateKeyFile));
            certificate.setText(nz(p.certificateFile));
            agentAuth.setValue(p.agentAuth);
            keyboardInteractive.setValue(p.keyboardInteractive);
            tisAuth.setValue(p.tisAuth);
            gssapiAuth.setValue(p.gssapiAuth);
            gssapiKex.setValue(p.gssapiKex);
            gssapiDelegation.setValue(p.gssapiDelegation);
            changeUsername.setValue(p.changeUsername);
            bypassAuth.setValue(p.bypassAuth);
            noTrivialAuth.setValue(toggle(p.noTrivialAuth));
            authPlugin.setText(nz(p.authPlugin));

            sshVersion.setValue(p.sshVersion);
            addressFamily.setValue(p.addressFamily);
            compression.setValue(p.compression);
            agentForwarding.setValue(p.agentForwarding);
            x11Forwarding.setValue(p.x11Forwarding);
            pty.setValue(p.pty);
            connectionSharing.setValue(p.connectionSharing);
            noShell.setValue(toggle(p.noShell));
            remoteCommand.setText(nz(p.remoteCommand));
            logicalHost.setText(nz(p.logicalHost));
            hostKeys.setText(String.join("\n", p.hostKeys));
            tunnels.setAll(p.tunnels.stream().map(t -> Json.copy(t, Tunnel.class)).toList());

            proxyType.setValue(p.proxyType);
            proxyHost.setText(nz(p.proxyHost));
            proxyPort.setText(p.proxyPort == null ? "" : p.proxyPort.toString());
            proxyUsername.setText(nz(p.proxyUsername));
            proxyPassword.setText(nz(p.proxyPassword));
            proxyCommand.setText(nz(p.proxyCommand));
            proxyDns.setValue(p.proxyDns);
            proxyLocalhost.setValue(p.proxyLocalhost);
            proxyExcludes.setText(nz(p.proxyExcludes));

            logMode.setValue(p.logMode);
            logFile.setText(nz(p.logFile));
            logClash.setValue(p.logClash);
            preConnect.setText(nz(p.preConnectCommand));
            restrictAcl.setValue(toggle(p.restrictAcl));
            verbose.setValue(toggle(p.verbose));
            extraArgs.setText(nz(p.extraArgs));

            runMode.setValue(p.runMode);
            sudoPassword.setText(nz(p.sudoPassword));
            setCombo(terminalType, p.terminalType);
            setCombo(charset, p.charset);
            keepAlive.setText(p.keepAliveSeconds == null ? "" : p.keepAliveSeconds.toString());
            antiIdle.setText(p.antiIdleSeconds == null ? "" : p.antiIdleSeconds.toString());
            antiIdleText.setText(nz(p.antiIdleText));
            theme.setValue(nz(p.terminalTheme));
            Integer fg = TerminalTheme.parseHex(p.foregroundColor);
            Integer bg = TerminalTheme.parseHex(p.backgroundColor);
            overrideFg.setSelected(fg != null);
            overrideBg.setSelected(bg != null);
            TerminalLook base = TerminalLook.resolve(null, appSettings);
            if (fg != null) foreground.setValue(base.fx(fg));
            if (bg != null) background.setValue(base.fx(bg));
            setCombo(fontFamily, p.fontFamily);
            fontSize.setText(p.fontSize == 0 ? "" : display(p.fontSize));
            copyOnSelect.setValue(p.copyOnSelect == null ? Toggle.DEFAULT : p.copyOnSelect);
            pasteButton.setValue(p.pasteButton == null ? Profile.PasteButton.DEFAULT : p.pasteButton);
            commands.setCommands(p.commands);

            for (TextInputControl c : List.of(port, proxyPort, keepAlive, antiIdle, fontSize)) markError(c, false);
        } finally {
            loading = false;
        }
        recomputeHints();
    }

    /** The edited profile or group. Invalid numbers are left out (see {@link #validate()}). */
    public Profile read() {
        Profile p = Json.copy(original, Profile.class);
        p.name = name.getText().trim();
        p.groupId = id(group.getValue());
        UserAccount u = user.getValue();
        p.userId = u == null || u == NO_USER ? null : u.id;
        p.protocol = protocol.getValue();
        p.host = host.getText().trim();
        p.port = parsePort(port.getText());
        p.username = username.getText().trim();
        p.baseSession = comboText(baseSession);
        p.notes = notes.getText();

        p.serialLine = serialLine.getText().trim();
        Integer speed = parseInt(comboText(serialSpeed));
        p.serialSpeed = speed == null || speed <= 0 ? null : speed;
        p.serialDataBits = serialDataBits.getValue();
        p.serialStopBits = serialStopBits.getValue();
        p.serialParity = serialParity.getValue();
        p.serialFlowControl = serialFlow.getValue();

        p.password = emptyToNull(password.getText());
        p.privateKeyFile = privateKey.getText().trim();
        p.certificateFile = certificate.getText().trim();
        p.agentAuth = agentAuth.getValue();
        p.keyboardInteractive = keyboardInteractive.getValue();
        p.tisAuth = tisAuth.getValue();
        p.gssapiAuth = gssapiAuth.getValue();
        p.gssapiKex = gssapiKex.getValue();
        p.gssapiDelegation = gssapiDelegation.getValue();
        p.changeUsername = changeUsername.getValue();
        p.bypassAuth = bypassAuth.getValue();
        p.noTrivialAuth = bool(noTrivialAuth.getValue());
        p.authPlugin = authPlugin.getText().trim();

        p.sshVersion = sshVersion.getValue();
        p.addressFamily = addressFamily.getValue();
        p.compression = compression.getValue();
        p.agentForwarding = agentForwarding.getValue();
        p.x11Forwarding = x11Forwarding.getValue();
        p.pty = pty.getValue();
        p.connectionSharing = connectionSharing.getValue();
        p.noShell = bool(noShell.getValue());
        p.remoteCommand = remoteCommand.getText();
        p.logicalHost = logicalHost.getText().trim();
        p.hostKeys = Arrays.stream(hostKeys.getText().split("\\R")).map(String::trim).filter(s -> !s.isEmpty()).toList();
        p.tunnels = new ArrayList<>(tunnels);

        p.proxyType = proxyType.getValue();
        p.jumpProfileId = id(jumpProfile.getValue());
        p.proxyHost = proxyHost.getText().trim();
        p.proxyPort = parsePort(proxyPort.getText());
        p.proxyUsername = proxyUsername.getText().trim();
        p.proxyPassword = emptyToNull(proxyPassword.getText());
        p.proxyCommand = proxyCommand.getText();
        p.proxyDns = proxyDns.getValue();
        p.proxyLocalhost = proxyLocalhost.getValue();
        p.proxyExcludes = proxyExcludes.getText().trim();

        p.logMode = logMode.getValue();
        p.logFile = logFile.getText().trim();
        p.logClash = logClash.getValue();
        p.preConnectCommand = preConnect.getText().trim();
        p.restrictAcl = bool(restrictAcl.getValue());
        p.verbose = bool(verbose.getValue());
        p.extraArgs = extraArgs.getText().trim();

        p.runMode = runMode.getValue();
        p.sudoPassword = emptyToNull(sudoPassword.getText());
        p.terminalType = comboText(terminalType);
        p.charset = comboText(charset);
        Integer ka = parseInt(keepAlive.getText());
        p.keepAliveSeconds = ka == null || ka < 0 ? null : ka;
        Integer idle = parseInt(antiIdle.getText());
        p.antiIdleSeconds = idle == null || idle < 0 ? null : idle;
        p.antiIdleText = antiIdleText.getText();
        p.terminalTheme = theme.getValue() == null ? "" : theme.getValue();
        p.foregroundColor = overrideFg.isSelected() ? hex(foreground.getValue()) : "";
        p.backgroundColor = overrideBg.isSelected() ? hex(background.getValue()) : "";
        p.fontFamily = comboText(fontFamily);
        Float size = parseFloat(fontSize.getText());
        p.fontSize = size == null || size <= 0 ? 0 : size;
        p.copyOnSelect = copyOnSelect.getValue();
        p.pasteButton = pasteButton.getValue();
        p.commands = commands.getCommands();
        return p;
    }

    public boolean isDirty() {
        return !Json.write(read()).equals(Json.write(original));
    }

    /** @return validation errors, empty when the profile can be saved */
    public List<String> validate() {
        List<String> errors = new ArrayList<>();
        markError(name, name.getText().isBlank());
        if (name.getText().isBlank()) errors.add(groupMode ? "The group needs a name." : "The profile needs a name.");
        boolean badPort = !port.getText().isBlank() && parsePort(port.getText()) == null;
        markError(port, badPort);
        if (badPort) errors.add("Port must be a number between 1 and 65535.");
        boolean badProxyPort = !proxyPort.getText().isBlank() && parsePort(proxyPort.getText()) == null;
        markError(proxyPort, badProxyPort);
        if (badProxyPort) errors.add("Proxy port must be a number between 1 and 65535.");
        Integer speed = parseInt(comboText(serialSpeed));
        if (!comboText(serialSpeed).isEmpty() && (speed == null || speed <= 0)) {
            errors.add("Serial speed must be a positive number.");
        }
        Integer ka = parseInt(keepAlive.getText());
        boolean badKeepAlive = !keepAlive.getText().isBlank() && (ka == null || ka < 0);
        markError(keepAlive, badKeepAlive);
        if (badKeepAlive) errors.add("Keep-alive must be a number of seconds (0 = off).");
        Integer idle = parseInt(antiIdle.getText());
        boolean badIdle = !antiIdle.getText().isBlank() && (idle == null || idle < 0);
        markError(antiIdle, badIdle);
        if (badIdle) errors.add("\"Send when idle after\" must be a number of seconds (0 = off).");
        Float size = parseFloat(fontSize.getText());
        boolean badSize = !fontSize.getText().isBlank() && (size == null || size <= 0 || size > 96);
        markError(fontSize, badSize);
        if (badSize) errors.add("Font size must be a number between 1 and 96.");
        if (!groupMode) {
            Profile r = store.resolve(read());
            if (r.protocol != Protocol.SERIAL && r.host.isBlank() && r.baseSession.isBlank()) {
                errors.add("Enter a host name, or choose a base PuTTY session (here or in the group).");
            }
        }
        return errors;
    }

    public void focusName() {
        tabs.getSelectionModel().selectFirst();
        name.requestFocus();
        name.selectAll();
    }

    // ================================================================================================================
    // Helpers

    private void observeAll() {
        List<Observable> props = new ArrayList<>();
        for (TextInputControl c : List.of(name, host, port, username, notes, serialLine, password, privateKey,
                certificate, authPlugin, remoteCommand, sudoPassword, logicalHost, hostKeys, proxyHost, proxyPort,
                proxyUsername, proxyPassword, proxyCommand, proxyExcludes, logFile, preConnect, extraArgs, keepAlive,
                antiIdle, antiIdleText, fontSize)) {
            props.add(c.textProperty());
        }
        for (ComboBox<String> c : List.of(baseSession, serialSpeed, terminalType, charset, fontFamily)) {
            props.add(c.getEditor().textProperty());
            props.add(c.valueProperty());
        }
        props.add(theme.valueProperty());
        props.add(overrideFg.selectedProperty());
        props.add(overrideBg.selectedProperty());
        props.add(foreground.valueProperty());
        props.add(background.valueProperty());
        // the preview follows every appearance change, also while loading
        for (Observable o : List.of(theme.valueProperty(), overrideFg.selectedProperty(), overrideBg.selectedProperty(),
                foreground.valueProperty(), background.valueProperty(), fontFamily.getEditor().textProperty(),
                fontSize.textProperty())) {
            o.addListener(x -> updatePreview());
        }
        for (ComboBox<?> c : List.of(group, user, protocol, serialDataBits, serialStopBits, serialParity, serialFlow,
                agentAuth, keyboardInteractive, tisAuth, gssapiAuth, gssapiKex, gssapiDelegation, changeUsername,
                bypassAuth, noTrivialAuth, sshVersion, addressFamily, compression, agentForwarding, x11Forwarding,
                pty, connectionSharing, noShell, proxyType, jumpProfile, proxyDns, proxyLocalhost, logMode, logClash,
                restrictAcl, verbose, runMode, copyOnSelect, pasteButton)) {
            props.add(c.valueProperty());
        }
        props.add(tunnels);
        for (Observable o : props) {
            o.addListener(x -> fireChange());
        }
    }

    private void fireChange() {
        if (!loading) listeners.forEach(Runnable::run);
    }

    /** Preview of the look the profile gets, and the colours it inherits in the pickers not overridden. */
    private void updatePreview() {
        if (previewing) return;
        previewing = true;
        try {
            TerminalLook look = TerminalLook.resolve(store.resolve(read()), appSettings);
            themePreview.show(look);
            showColour(foreground, overrideFg, look.fx(look.theme().foreground()));
            showColour(background, overrideBg, look.fx(look.theme().background()));
        } catch (RuntimeException ignored) {
            // editor not fully initialised yet
        } finally {
            previewing = false;
        }
    }

    /** A picker not overridden shows the inherited colour (set only when it differs: pickers fire on any set). */
    private static void showColour(ColorPicker picker, CheckBox override, javafx.scene.paint.Color c) {
        if (!override.isSelected() && !c.equals(picker.getValue())) picker.setValue(c);
    }

    /** Called when the application defaults change, so "Application default" labels and previews stay right. */
    public void refreshAppearance() {
        recomputeHints();
    }

    static List<String> monospaceFamilies() {
        return javafx.scene.text.Font.getFamilies().stream()
                .filter(f -> f.matches("(?i).*(mono|consol|courier|cascadia|code|fixed|lucida console|menlo|hack|fira"
                        + "|jetbrains|source code|inconsolata|terminal).*"))
                .toList();
    }

    private static String hex(javafx.scene.paint.Color c) {
        return String.format("#%02X%02X%02X", (int) Math.round(c.getRed() * 255),
                (int) Math.round(c.getGreen() * 255), (int) Math.round(c.getBlue() * 255));
    }

    private UserAccount selectedUser() {
        UserAccount u = user.getValue();
        return u == null || u == NO_USER ? null : u;
    }

    private class GroupCell extends ListCell<Profile> {
        @Override
        protected void updateItem(Profile g, boolean empty) {
            super.updateItem(g, empty);
            setText(empty || g == null ? null : g == TOP_LEVEL ? g.name : store.groupPath(g.id));
        }
    }

    private static Profile sentinel(String label) {
        Profile p = new Profile();
        p.id = "";
        p.name = label;
        return p;
    }

    /** Id of a chosen profile or group, null for the "none" entries. */
    private static String id(Profile p) {
        return p == null || p.id.isEmpty() ? null : p.id;
    }

    private static Toggle toggle(Boolean b) {
        return b == null ? Toggle.DEFAULT : b ? Toggle.ON : Toggle.OFF;
    }

    private static Boolean bool(Toggle t) {
        return t == null || t == Toggle.DEFAULT ? null : t == Toggle.ON;
    }

    private static void setCombo(ComboBox<String> c, String value) {
        c.setValue(nz(value));
        c.getEditor().setText(nz(value));
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private static String emptyToNull(String s) {
        return s == null || s.isEmpty() ? null : s;
    }

    private static String comboText(ComboBox<String> c) {
        String t = c.isEditable() ? c.getEditor().getText() : c.getValue();
        return t == null ? "" : t.trim();
    }

    static Integer parsePort(String s) {
        Integer i = parseInt(s);
        return i != null && i > 0 && i <= 65535 ? i : null;
    }

    private static Integer parseInt(String s) {
        try {
            return s == null || s.isBlank() ? null : Integer.valueOf(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Float parseFloat(String s) {
        try {
            return s == null || s.isBlank() ? null : Float.valueOf(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static void markError(Node n, boolean error) {
        n.getStyleClass().remove("error");
        if (error) n.getStyleClass().add("error");
    }

    @SafeVarargs
    private static <T> ComboBox<T> combo(T... values) {
        ComboBox<T> c = new ComboBox<>(FXCollections.observableArrayList(values));
        c.setValue(values[0]);
        c.setMaxWidth(Double.MAX_VALUE);
        return c;
    }

    /** A list whose first entry, null, means "unset" (inherited or default). */
    @SafeVarargs
    private static <T> ComboBox<T> nullableCombo(T... values) {
        ObservableList<T> items = FXCollections.observableArrayList();
        items.add(null);
        items.addAll(values);
        ComboBox<T> c = new ComboBox<>(items);
        c.setMaxWidth(Double.MAX_VALUE);
        return c;
    }

    private static ComboBox<Toggle> toggle() {
        ComboBox<Toggle> c = combo(Toggle.values());
        c.setMaxWidth(260);
        return c;
    }

    private static ComboBox<String> editableCombo() {
        ComboBox<String> c = new ComboBox<>();
        c.setEditable(true);
        c.setMaxWidth(Double.MAX_VALUE);
        return c;
    }
}
