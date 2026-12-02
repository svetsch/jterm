package jterm.ui;

import javafx.beans.Observable;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ColorPicker;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ListCell;
import javafx.scene.control.PasswordField;
import javafx.scene.control.Spinner;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;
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
import jterm.store.AppSettings;
import jterm.store.Json;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;

/** Tabbed editor for one profile. Works on a copy; {@link #read()} returns the edited profile. */
public class ProfileEditor {

    private static final Profile NO_JUMP = new Profile();

    static {
        NO_JUMP.id = "";
        NO_JUMP.name = "(none: use the proxy host field)";
    }

    private final TabPane tabs = new TabPane();
    private final List<Runnable> listeners = new ArrayList<>();
    private boolean loading;
    private Profile original = new Profile();
    private List<Profile> allProfiles = List.of();

    // Session
    private final TextField name = new TextField();
    private final ComboBox<String> group = editableCombo();
    private final ComboBox<Protocol> protocol = combo(Protocol.values());
    private final TextField host = new TextField();
    private final TextField port = new TextField();
    private final TextField username = new TextField();
    private final ComboBox<String> baseSession = editableCombo();
    private final TextArea notes = new TextArea();
    // Serial
    private final TextField serialLine = new TextField();
    private final ComboBox<String> serialSpeed = editableCombo();
    private final ComboBox<Integer> serialDataBits = combo(5, 6, 7, 8, 9);
    private final ComboBox<StopBits> serialStopBits = combo(StopBits.values());
    private final ComboBox<Parity> serialParity = combo(Parity.values());
    private final ComboBox<FlowControl> serialFlow = combo(FlowControl.values());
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
    private final CheckBox noTrivialAuth = new CheckBox("Disconnect if authentication succeeds trivially");
    private final TextField authPlugin = new TextField();
    // SSH
    private final ComboBox<SshVersion> sshVersion = combo(SshVersion.values());
    private final ComboBox<AddressFamily> addressFamily = combo(AddressFamily.values());
    private final ComboBox<Toggle> compression = toggle();
    private final ComboBox<Toggle> agentForwarding = toggle();
    private final ComboBox<Toggle> x11Forwarding = toggle();
    private final ComboBox<Toggle> pty = toggle();
    private final ComboBox<Toggle> connectionSharing = toggle();
    private final CheckBox noShell = new CheckBox("Don't start a shell or command at all (-N)");
    private final TextArea remoteCommand = new TextArea();
    private final TextField logicalHost = new TextField();
    private final TextArea hostKeys = new TextArea();
    private final ObservableList<Tunnel> tunnels = FXCollections.observableArrayList();
    private final TableView<Tunnel> tunnelTable = new TableView<>(tunnels);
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
    private final CheckBox restrictAcl = new CheckBox("Restrict the PuTTY process ACL (-restrict-acl)");
    private final CheckBox verbose = new CheckBox("Verbose messages (-v)");
    private final TextField extraArgs = new TextField();
    // Terminal & commands
    private final ComboBox<Profile.RunMode> runMode = combo(Profile.RunMode.values());
    private final PasswordField sudoPassword = new PasswordField();
    private final ComboBox<String> terminalType = editableCombo();
    private final ComboBox<String> charset = editableCombo();
    private final Spinner<Integer> keepAlive = new Spinner<>(0, 3600, 30);
    private final CommandListEditor commands = new CommandListEditor();
    // Appearance
    private final ComboBox<String> theme = new ComboBox<>();
    private final CheckBox overrideFg = new CheckBox("Override");
    private final ColorPicker foreground = new ColorPicker();
    private final CheckBox overrideBg = new CheckBox("Override");
    private final ColorPicker background = new ColorPicker();
    private final ComboBox<String> fontFamily = editableCombo();
    private final Spinner<Integer> fontSize = new Spinner<>(0, 48, 0);
    private final ThemePreview themePreview = new ThemePreview();
    private final ComboBox<Toggle> copyOnSelect = toggle();
    private final ComboBox<Profile.PasteButton> pasteButton = combo(Profile.PasteButton.values());
    private final AppSettings appSettings;

    private Tab authTab;
    private Tab sshTab;
    private final Supplier<Window> owner;

    public ProfileEditor(Supplier<Window> owner, AppSettings appSettings) {
        this.owner = owner;
        this.appSettings = appSettings;
        serialSpeed.getItems().addAll("300", "1200", "2400", "4800", "9600", "19200", "38400", "57600", "115200", "230400", "460800", "921600");
        notes.setPrefRowCount(4);
        notes.setWrapText(true);
        remoteCommand.setPrefRowCount(3);
        hostKeys.setPrefRowCount(3);
        proxyCommand.setPrefRowCount(2);
        jumpProfile.setMaxWidth(Double.MAX_VALUE);
        jumpProfile.setButtonCell(new ProfileCell());
        jumpProfile.setCellFactory(lv -> new ProfileCell());
        port.setPrefColumnCount(6);
        proxyPort.setPrefColumnCount(6);

        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabs.getTabs().addAll(
                new Tab("Session", sessionTab()),
                authTab = new Tab("Authentication", authTab()),
                sshTab = new Tab("SSH", sshTab()),
                new Tab("Proxy / jump host", proxyTab()),
                new Tab("Terminal & commands", terminalTab()),
                new Tab("Logging & advanced", advancedTab()));

        protocol.valueProperty().addListener((o, a, b) -> updateEnablement());
        proxyType.valueProperty().addListener((o, a, b) -> updateEnablement());
        jumpProfile.valueProperty().addListener((o, a, b) -> updateEnablement());
        logMode.valueProperty().addListener((o, a, b) -> updateEnablement());
        observeAll();
    }

    public Node node() {
        return tabs;
    }

    public void onChange(Runnable r) {
        listeners.add(r);
    }

    // ================================================================================================================
    // Layout

    private Node sessionTab() {
        Form f = new Form();
        f.section("Profile");
        f.row("Name", name);
        f.row("Group", group, "Profiles are grouped by this name in the list.");
        f.section("Connection");
        f.row("Connection type", protocol);
        f.row("Host name / IP", host);
        port.setPromptText("default");
        f.row("Port", Form.hbox(port), "Leave empty for the protocol's (or base session's) default port.");
        f.row("User name", username);
        baseSession.setPromptText("(none)");
        f.row("Base PuTTY session", baseSession,
                "Saved PuTTY session loaded first (-load): colours, fonts, terminal, keyboard... Every option set "
                        + "in this profile overrides it.");
        Node serialHeader = f.section("Serial line");
        serialHeader.visibleProperty().bind(protocol.valueProperty().isEqualTo(Protocol.SERIAL));
        f.row("Serial line", serialLine);
        f.row("Speed (baud)", serialSpeed);
        f.row("Data bits", serialDataBits);
        f.row("Stop bits", serialStopBits);
        f.row("Parity", serialParity);
        f.row("Flow control", serialFlow);
        f.section("Notes");
        f.full(notes);
        // serial-only / network-only rows
        for (Node n : List.of(serialLine, serialSpeed, serialDataBits, serialStopBits, serialParity, serialFlow)) {
            n.visibleProperty().bind(protocol.valueProperty().isEqualTo(Protocol.SERIAL));
        }
        return f.scrollable();
    }

    private Node authTab() {
        Form f = new Form();
        f.section("Credentials");
        Button clearPw = new Button("Clear");
        clearPw.setOnAction(e -> password.clear());
        f.row("Password", Form.hbox(revealable(password), clearPw),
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
        f.row("", noTrivialAuth);
        authPlugin.setPromptText("command line of an authentication plugin");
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
        f.row("", noShell);
        remoteCommand.setPromptText("command to run instead of a shell");
        f.row("Remote command", remoteCommand);
        f.section("Forwarding");
        f.row("Agent forwarding", agentForwarding);
        f.row("X11 forwarding", x11Forwarding);
        f.row("Tunnels", tunnelEditor());
        f.section("Host keys");
        logicalHost.setPromptText("host[:port]");
        f.row("Logical host name", logicalHost, "Host name used for host key checking (-loghost).");
        hostKeys.setPromptText("SHA256:... (one fingerprint per line)");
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
        tunnelTable.setPlaceholder(new javafx.scene.control.Label("No port forwarding"));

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
        proxyHost.setPromptText("host name, IP or PuTTY saved session name");
        f.row("Proxy host", proxyHost);
        proxyPort.setPromptText("default");
        f.row("Proxy port", Form.hbox(proxyPort));
        f.row("Proxy user name", proxyUsername);
        f.row("Proxy password", Form.hbox(revealable(proxyPassword)),
                "PuTTY reads it only from a saved session: it is written in clear text into the generated PuTTY "
                        + "session. Leave empty to be prompted.");
        proxyCommand.setPromptText("connect %host %port\\n");
        f.row("Command", proxyCommand,
                "Telnet proxy command, local proxy command, or remote command / subsystem for SSH proxies. "
                        + "%host, %port, %user, %pass, %proxyhost, %proxyport are substituted; \\\\ for a backslash.");
        f.section("Options");
        f.row("DNS lookup at proxy end", proxyDns);
        f.row("Proxy local connections", proxyLocalhost);
        proxyExcludes.setPromptText("e.g. 10.0.0.0/8, *.example.com");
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
        theme.setCellFactory(lv -> new ThemeNameCell());
        theme.setButtonCell(new ThemeNameCell());
        f.row("Colour scheme", theme);
        foreground.disableProperty().bind(overrideFg.selectedProperty().not());
        background.disableProperty().bind(overrideBg.selectedProperty().not());
        f.row("Text colour", new HBox(8, overrideFg, foreground));
        f.row("Background", new HBox(8, overrideBg, background));
        fontFamily.getItems().add("");
        fontFamily.getItems().addAll(monospaceFamilies());
        fontFamily.setPromptText("application default");
        f.row("Font", fontFamily);
        fontSize.setEditable(true);
        f.row("Font size", fontSize, "0 = application default. Changes apply to newly opened tabs and reconnections.");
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
        keepAlive.setEditable(true);
        f.row("SSH keep-alive (s)", keepAlive, "0 disables keep-alive packets.");
        f.section("Predefined commands");
        Button clearSudo = new Button("Clear");
        clearSudo.setOnAction(e -> sudoPassword.clear());
        sudoPassword.setPromptText("empty = use the login password");
        f.row("sudo password", Form.hbox(revealable(sudoPassword), clearSudo),
                "Typed automatically when a command marked \"auto password\" meets a password prompt. "
                        + "Global commands are edited in Tools > Global commands.");
        f.full(commands.node());
        commands.onChange(this::fireChange);
        return f.scrollable();
    }

    private Node advancedTab() {
        Form f = new Form();
        f.section("Session logging");
        f.row("Log", logMode);
        logFile.setPromptText("e.g. C:\\logs\\&H-&Y&M&D-&T.log");
        f.row("Log file", fileField(logFile, "Log file", "*.log", "*.*"),
                "&H host, &P port, &Y &M &D date, &T time.");
        f.row("If the log file exists", logClash);
        f.section("Advanced");
        f.row("Pre-connect command", preConnect, "Local command run before connecting (-preconnectcommand).");
        f.row("", restrictAcl);
        f.row("", verbose);
        extraArgs.setPromptText("additional putty.exe arguments, \"quoted\" when containing spaces");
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

    private void updateEnablement() {
        Protocol p = protocol.getValue();
        boolean ssh = p != null && p.isSsh();
        boolean serial = p == Protocol.SERIAL;
        authTab.setDisable(!(ssh || p == Protocol.TELNET || p == Protocol.RLOGIN));
        sshTab.setDisable(!ssh);
        host.setDisable(serial);
        port.setDisable(serial);
        username.setDisable(serial);

        ProxyType pt = proxyType.getValue();
        boolean proxy = pt != null && pt != ProxyType.INHERIT && pt != ProxyType.NONE;
        boolean sshProxy = pt != null && pt.isSsh();
        boolean jump = sshProxy && jumpProfile.getValue() != null && jumpProfile.getValue() != NO_JUMP;
        jumpProfile.setDisable(!sshProxy);
        proxyHost.setDisable(!proxy || jump || pt == ProxyType.LOCAL);
        proxyPort.setDisable(!proxy || jump || pt == ProxyType.LOCAL);
        proxyUsername.setDisable(!proxy || jump || pt == ProxyType.LOCAL);
        proxyPassword.setDisable(!proxy || jump || pt == ProxyType.LOCAL);
        proxyCommand.setDisable(pt == null || !pt.usesCommand());

        LogMode lm = logMode.getValue();
        logFile.setDisable(lm == null || lm == LogMode.DEFAULT || lm == LogMode.NONE);
    }

    // ================================================================================================================
    // Data

    /** Profiles offered as jump hosts (the edited profile is excluded on load). */
    public void setAvailableProfiles(List<Profile> profiles, List<String> groups, List<String> puttySessions) {
        loading = true;
        try {
            allProfiles = List.copyOf(profiles);
            Profile selectedJump = jumpProfile.getValue();
            fillJumpProfiles(selectedJump == null || selectedJump == NO_JUMP ? null : selectedJump.id);
            String g = group.getValue();
            group.getItems().setAll(groups);
            group.setValue(g);
            String b = baseSession.getValue();
            baseSession.getItems().setAll(puttySessions);
            baseSession.setValue(b);
        } finally {
            loading = false;
        }
    }

    /** Jump host choices: every other profile; selects the given id (or none). */
    private void fillJumpProfiles(String selectedId) {
        List<Profile> jumps = new ArrayList<>();
        jumps.add(NO_JUMP);
        allProfiles.stream().filter(p -> !p.id.equals(original.id))
                .sorted((a, b) -> a.name.compareToIgnoreCase(b.name)).forEach(jumps::add);
        jumpProfile.getItems().setAll(jumps);
        jumpProfile.setValue(jumps.stream().filter(p -> selectedId != null && p.id.equals(selectedId))
                .findFirst().orElse(NO_JUMP));
    }

    public void load(Profile p) {
        loading = true;
        // passwords are masked again whenever another profile is shown
        revealButtons.forEach(b -> b.setSelected(false));
        try {
            original = Json.copy(p, Profile.class);

            name.setText(p.name);
            group.setValue(p.group);
            group.getEditor().setText(p.group);
            protocol.setValue(p.protocol);
            host.setText(p.host);
            port.setText(p.port == null ? "" : p.port.toString());
            username.setText(p.username);
            baseSession.setValue(p.baseSession);
            baseSession.getEditor().setText(p.baseSession);
            notes.setText(p.notes);

            serialLine.setText(p.serialLine);
            serialSpeed.setValue(String.valueOf(p.serialSpeed));
            serialSpeed.getEditor().setText(String.valueOf(p.serialSpeed));
            serialDataBits.setValue(p.serialDataBits);
            serialStopBits.setValue(p.serialStopBits);
            serialParity.setValue(p.serialParity);
            serialFlow.setValue(p.serialFlowControl);

            password.setText(nz(p.password));
            privateKey.setText(p.privateKeyFile);
            certificate.setText(p.certificateFile);
            agentAuth.setValue(p.agentAuth);
            keyboardInteractive.setValue(p.keyboardInteractive);
            tisAuth.setValue(p.tisAuth);
            gssapiAuth.setValue(p.gssapiAuth);
            gssapiKex.setValue(p.gssapiKex);
            gssapiDelegation.setValue(p.gssapiDelegation);
            changeUsername.setValue(p.changeUsername);
            bypassAuth.setValue(p.bypassAuth);
            noTrivialAuth.setSelected(p.noTrivialAuth);
            authPlugin.setText(p.authPlugin);

            sshVersion.setValue(p.sshVersion);
            addressFamily.setValue(p.addressFamily);
            compression.setValue(p.compression);
            agentForwarding.setValue(p.agentForwarding);
            x11Forwarding.setValue(p.x11Forwarding);
            pty.setValue(p.pty);
            connectionSharing.setValue(p.connectionSharing);
            noShell.setSelected(p.noShell);
            remoteCommand.setText(p.remoteCommand);
            logicalHost.setText(p.logicalHost);
            hostKeys.setText(String.join("\n", p.hostKeys));
            tunnels.setAll(p.tunnels.stream().map(t -> Json.copy(t, Tunnel.class)).toList());

            proxyType.setValue(p.proxyType);
            fillJumpProfiles(p.jumpProfileId);
            proxyHost.setText(p.proxyHost);
            proxyPort.setText(p.proxyPort == null ? "" : p.proxyPort.toString());
            proxyUsername.setText(p.proxyUsername);
            proxyPassword.setText(nz(p.proxyPassword));
            proxyCommand.setText(p.proxyCommand);
            proxyDns.setValue(p.proxyDns);
            proxyLocalhost.setValue(p.proxyLocalhost);
            proxyExcludes.setText(p.proxyExcludes);

            logMode.setValue(p.logMode);
            logFile.setText(p.logFile);
            logClash.setValue(p.logClash);
            preConnect.setText(p.preConnectCommand);
            restrictAcl.setSelected(p.restrictAcl);
            verbose.setSelected(p.verbose);
            extraArgs.setText(p.extraArgs);

            runMode.setValue(p.runMode);
            sudoPassword.setText(nz(p.sudoPassword));
            terminalType.setValue(p.terminalType);
            terminalType.getEditor().setText(p.terminalType);
            charset.setValue(p.charset);
            charset.getEditor().setText(p.charset);
            keepAlive.getValueFactory().setValue(p.keepAliveSeconds);
            theme.setValue(p.terminalTheme == null ? "" : p.terminalTheme);
            TerminalLook base = TerminalLook.resolve(null, appSettings);
            Integer fg = TerminalTheme.parseHex(p.foregroundColor);
            Integer bg = TerminalTheme.parseHex(p.backgroundColor);
            overrideFg.setSelected(fg != null);
            overrideBg.setSelected(bg != null);
            TerminalTheme shown = TerminalTheme.find(p.terminalTheme).orElse(base.theme());
            foreground.setValue(base.fx(fg != null ? fg : shown.foreground()));
            background.setValue(base.fx(bg != null ? bg : shown.background()));
            fontFamily.setValue(p.fontFamily == null ? "" : p.fontFamily);
            fontFamily.getEditor().setText(p.fontFamily == null ? "" : p.fontFamily);
            fontSize.getValueFactory().setValue(Math.round(p.fontSize));
            copyOnSelect.setValue(p.copyOnSelect == null ? Toggle.DEFAULT : p.copyOnSelect);
            pasteButton.setValue(p.pasteButton == null ? Profile.PasteButton.DEFAULT : p.pasteButton);
            commands.setCommands(p.commands);

            for (TextInputControl c : List.of(port, proxyPort)) markError(c, false);
            updateEnablement();
        } finally {
            loading = false;
        }
        updatePreview();
    }

    /** The edited profile. Invalid numbers are left out (see {@link #validate()}). */
    public Profile read() {
        Profile p = Json.copy(original, Profile.class);
        p.name = name.getText().trim();
        p.group = comboText(group);
        p.protocol = protocol.getValue();
        p.host = host.getText().trim();
        p.port = parsePort(port.getText());
        p.username = username.getText().trim();
        p.baseSession = comboText(baseSession);
        p.notes = notes.getText();

        p.serialLine = serialLine.getText().trim();
        Integer speed = parseInt(comboText(serialSpeed));
        p.serialSpeed = speed == null || speed <= 0 ? original.serialSpeed : speed;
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
        p.noTrivialAuth = noTrivialAuth.isSelected();
        p.authPlugin = authPlugin.getText().trim();

        p.sshVersion = sshVersion.getValue();
        p.addressFamily = addressFamily.getValue();
        p.compression = compression.getValue();
        p.agentForwarding = agentForwarding.getValue();
        p.x11Forwarding = x11Forwarding.getValue();
        p.pty = pty.getValue();
        p.connectionSharing = connectionSharing.getValue();
        p.noShell = noShell.isSelected();
        p.remoteCommand = remoteCommand.getText();
        p.logicalHost = logicalHost.getText().trim();
        p.hostKeys = Arrays.stream(hostKeys.getText().split("\\R")).map(String::trim).filter(s -> !s.isEmpty()).toList();
        p.tunnels = new ArrayList<>(tunnels);

        p.proxyType = proxyType.getValue();
        Profile jump = jumpProfile.getValue();
        p.jumpProfileId = jump == null || jump == NO_JUMP ? null : jump.id;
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
        p.restrictAcl = restrictAcl.isSelected();
        p.verbose = verbose.isSelected();
        p.extraArgs = extraArgs.getText().trim();

        p.runMode = runMode.getValue();
        p.sudoPassword = emptyToNull(sudoPassword.getText());
        p.terminalType = comboText(terminalType).isEmpty() ? "xterm-256color" : comboText(terminalType);
        p.charset = comboText(charset).isEmpty() ? "UTF-8" : comboText(charset);
        p.keepAliveSeconds = keepAlive.getValue();
        p.terminalTheme = theme.getValue() == null ? "" : theme.getValue();
        p.foregroundColor = overrideFg.isSelected() ? hex(foreground.getValue()) : "";
        p.backgroundColor = overrideBg.isSelected() ? hex(background.getValue()) : "";
        p.fontFamily = comboText(fontFamily);
        p.fontSize = fontSize.getValue() == null ? 0 : fontSize.getValue();
        p.copyOnSelect = copyOnSelect.getValue();
        p.pasteButton = pasteButton.getValue();
        p.commands = commands.getCommands();
        return p;
    }

    /** Plain password currently typed (for the command preview). */
    public String plainPassword() {
        return password.getText();
    }

    public boolean isDirty() {
        return !Json.write(read()).equals(Json.write(original));
    }

    /** @return validation errors, empty when the profile can be saved */
    public List<String> validate() {
        List<String> errors = new ArrayList<>();
        markError(name, name.getText().isBlank());
        if (name.getText().isBlank()) errors.add("The profile needs a name.");
        boolean badPort = !port.getText().isBlank() && parsePort(port.getText()) == null;
        markError(port, badPort);
        if (badPort) errors.add("Port must be a number between 1 and 65535.");
        boolean badProxyPort = !proxyPort.getText().isBlank() && parsePort(proxyPort.getText()) == null;
        markError(proxyPort, badProxyPort);
        if (badProxyPort) errors.add("Proxy port must be a number between 1 and 65535.");
        if (protocol.getValue() == Protocol.SERIAL && serialLine.getText().isBlank()) {
            errors.add("Serial connections need a serial line (e.g. COM1).");
        }
        Integer speed = parseInt(comboText(serialSpeed));
        if (protocol.getValue() == Protocol.SERIAL && (speed == null || speed <= 0)) {
            errors.add("Serial speed must be a positive number.");
        }
        if (protocol.getValue() != Protocol.SERIAL && host.getText().isBlank() && comboText(baseSession).isEmpty()) {
            errors.add("Enter a host name, or choose a base PuTTY session.");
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

    /** "Show" toggles of the password fields, reset to hidden when a profile is loaded. */
    private final List<ToggleButton> revealButtons = new ArrayList<>();

    /**
     * Wraps a password field with a "Show" toggle that swaps it for a plain text field sharing the same text.
     * The plain field follows the password field's prompt and disabled state.
     */
    private Node revealable(PasswordField field) {
        TextField plain = new TextField();
        plain.textProperty().bindBidirectional(field.textProperty());
        plain.promptTextProperty().bind(field.promptTextProperty());
        plain.disableProperty().bind(field.disableProperty());
        ToggleButton show = new ToggleButton("Show");
        show.setTooltip(new Tooltip("Show or hide the password"));
        show.setFocusTraversable(false);
        show.setMinWidth(javafx.scene.control.Control.USE_PREF_SIZE);
        show.disableProperty().bind(field.disableProperty());
        plain.visibleProperty().bind(show.selectedProperty());
        plain.managedProperty().bind(show.selectedProperty());
        field.visibleProperty().bind(show.selectedProperty().not());
        field.managedProperty().bind(show.selectedProperty().not());
        HBox box = Form.hbox(field, plain, show);
        HBox.setHgrow(box, Priority.ALWAYS);
        show.selectedProperty().addListener((o, was, now) -> {
            show.setText(now ? "Hide" : "Show");
            TextField target = now ? plain : field;
            if (field.isFocused() || plain.isFocused()) {
                target.requestFocus();
                target.end();
            }
        });
        revealButtons.add(show);
        return box;
    }

    private void observeAll() {
        List<Observable> props = new ArrayList<>();
        for (TextInputControl c : List.of(name, host, port, username, notes, serialLine, password, privateKey,
                certificate, authPlugin, remoteCommand, sudoPassword, logicalHost, hostKeys, proxyHost, proxyPort, proxyUsername,
                proxyPassword, proxyCommand, proxyExcludes, logFile, preConnect, extraArgs)) {
            props.add(c.textProperty());
        }
        for (ComboBox<?> c : List.of(group, baseSession, serialSpeed, terminalType, charset)) {
            props.add(c.getEditor().textProperty());
        }
        props.add(runMode.valueProperty());
        props.add(keepAlive.valueProperty());
        props.add(theme.valueProperty());
        props.add(overrideFg.selectedProperty());
        props.add(overrideBg.selectedProperty());
        props.add(foreground.valueProperty());
        props.add(background.valueProperty());
        props.add(fontFamily.getEditor().textProperty());
        props.add(fontFamily.valueProperty());
        props.add(fontSize.valueProperty());
        props.add(copyOnSelect.valueProperty());
        props.add(pasteButton.valueProperty());
        // the preview follows every appearance change, also while loading
        for (Observable o : List.of(theme.valueProperty(), overrideFg.selectedProperty(), overrideBg.selectedProperty(),
                foreground.valueProperty(), background.valueProperty(), fontFamily.getEditor().textProperty(),
                fontSize.valueProperty())) {
            o.addListener(x -> updatePreview());
        }
        // picking another scheme shows its colours in the (disabled) pickers
        theme.valueProperty().addListener((o, a, b) -> {
            TerminalLook base = TerminalLook.resolve(null, appSettings);
            TerminalTheme t = TerminalTheme.find(b).orElse(base.theme());
            if (!overrideFg.isSelected()) foreground.setValue(base.fx(t.foreground()));
            if (!overrideBg.isSelected()) background.setValue(base.fx(t.background()));
        });
        for (ComboBox<?> c : List.of(group, protocol, baseSession, serialSpeed, serialDataBits, serialStopBits,
                serialParity, serialFlow, agentAuth, keyboardInteractive, tisAuth, gssapiAuth, gssapiKex,
                gssapiDelegation, changeUsername, bypassAuth, sshVersion, addressFamily, compression, agentForwarding,
                x11Forwarding, pty, connectionSharing, proxyType, jumpProfile, proxyDns, proxyLocalhost, logMode,
                logClash)) {
            props.add(c.valueProperty());
        }
        for (CheckBox c : List.of(noTrivialAuth, noShell, restrictAcl, verbose)) props.add(c.selectedProperty());
        props.add(tunnels);
        for (Observable o : props) {
            o.addListener(x -> fireChange());
        }
    }

    private void fireChange() {
        if (!loading) listeners.forEach(Runnable::run);
    }

    private void updatePreview() {
        try {
            themePreview.show(TerminalLook.resolve(read(), appSettings));
        } catch (RuntimeException ignored) {
            // editor not fully initialised yet
        }
    }

    /** Called when the application defaults change, so "Application default" labels and previews stay right. */
    public void refreshAppearance() {
        theme.setButtonCell(new ThemeNameCell());
        updatePreview();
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

    private class ThemeNameCell extends ListCell<String> {
        @Override
        protected void updateItem(String item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setText(null);
            } else {
                setText(item.isEmpty() ? "Application default (" + appSettings.terminalTheme + ")" : item);
            }
        }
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

    private static ComboBox<Toggle> toggle() {
        ComboBox<Toggle> c = combo(Toggle.values());
        c.setMaxWidth(220);
        return c;
    }

    private static ComboBox<String> editableCombo() {
        ComboBox<String> c = new ComboBox<>();
        c.setEditable(true);
        c.setMaxWidth(Double.MAX_VALUE);
        return c;
    }

    private static class ProfileCell extends ListCell<Profile> {
        @Override
        protected void updateItem(Profile p, boolean empty) {
            super.updateItem(p, empty);
            if (empty || p == null) {
                setText(null);
            } else if (p == NO_JUMP) {
                setText(p.name);
            } else {
                String target = p.username.isBlank() ? p.host : p.username + "@" + p.host;
                setText(p.name + (target.isBlank() ? "" : "  (" + target + ")"));
            }
        }
    }
}
