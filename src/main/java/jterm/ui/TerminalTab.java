package jterm.ui;

import com.techsenger.jeditermfx.ui.JediTermFxWidget;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.Tab;
import javafx.scene.control.ToolBar;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.Circle;
import javafx.stage.Window;
import jterm.model.Command;
import jterm.model.Profile;
import jterm.store.AppSettings;
import jterm.term.Connector;
import jterm.term.Connectors;
import jterm.term.FxPrompts;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/** A closable tab running one built-in terminal connection. */
public class TerminalTab {

    private final Tab tab = new Tab();
    private final BorderPane root = new BorderPane();
    private final Label status = new Label();
    private final Circle light = new Circle(5);
    /** Buttons of the commands marked "show as a button". */
    private final HBox commandButtons = new HBox(4);
    private final Button reconnect = new Button("Reconnect");
    private final Button disconnect = new Button("Disconnect");
    /** Shows the remote files next to the terminal (SSH only). */
    /** Called when an SSH connection is up and its files can be browsed. */
    private Runnable onFilesAvailable = () -> {
    };
    /** Called when the connection ends (disconnect, failure, server closing it, tab closed). */
    private Runnable onFilesGone = () -> {
    };
    private final FilePanel files;
    /** CPU / memory / disk / IO of the host (SSH on Linux), in the toolbar or in the window's status bar. */
    private final HostStatsWidget stats = new HostStatsWidget();
    /** Holds the stats widget in the toolbar when it is shown there. */
    private final HBox statsSlot = new HBox();
    /** Room kept in the toolbar next to the statistics, for its overflow button and its padding. */
    private static final double STATS_RESERVE = 48;
    private jterm.term.HostStatsPoller poller;
    private int pollerInterval;

    private final String profileId;
    private final Function<String, Profile> profileLookup;
    private final Function<Profile, Profile> resolver;
    private final Supplier<List<Command>> globalCommands;
    private final AppSettings settings;
    private final Path knownHosts;
    private final Supplier<Window> owner;

    private Profile profile;
    private Connector connector;
    private JediTermFxWidget widget;
    private volatile boolean connected;

    /**
     * @param resolver completes the profile before connecting (fills blanks from its base PuTTY session)
     */
    public TerminalTab(Profile profile, Function<String, Profile> profileLookup, Function<Profile, Profile> resolver,
                       Supplier<List<Command>> globalCommands, AppSettings settings, Path knownHosts,
                       Supplier<Window> owner) {
        this.profileId = profile.id;
        this.profile = profile;
        this.profileLookup = profileLookup;
        this.resolver = resolver;
        this.globalCommands = globalCommands;
        this.settings = settings;
        this.knownHosts = knownHosts;
        this.owner = owner;
        this.files = new FilePanel(owner);

        tab.setText(profile.name);
        tab.setGraphic(light);
        tab.setContent(root);
        tab.setTooltip(new Tooltip(describe(profile)));
        tab.setOnClosed(e -> close());

        refreshCommandButtons();
        reconnect.setOnAction(e -> connect());
        disconnect.setOnAction(e -> disconnect());
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        // The statistics come first: a toolbar too narrow for its items (a split pane) moves the last ones into
        // its overflow menu, and the widget shrinks to the room it has instead.
        ToolBar bar = new ToolBar(statsSlot, commandButtons, spacer, status, reconnect, disconnect);
        bar.getStyleClass().add("terminal-toolbar");
        bar.widthProperty().addListener((o, a, w) -> stats.fit(w.doubleValue() - STATS_RESERVE));
        statsSlot.setManaged(false);
        root.setTop(bar);
    }

    public Tab tab() {
        return tab;
    }

    public String profileId() {
        return profileId;
    }

    /** The profile the tab last connected with (resolved). */
    public Profile profile() {
        return profile;
    }

    public boolean isConnected() {
        return connected;
    }

    // ---- Connection ------------------------------------------------------------------------------------------

    public void connect() {
        closeConnection();
        profile = profileLookup.apply(profileId) != null ? profileLookup.apply(profileId) : profile;
        tab.setText(profile.name);
        refreshCommandButtons();
        Profile effective = resolver.apply(profile);
        boolean ssh = effective.protocol == Profile.Protocol.SSH;
        files.setTitle(profile.name);
        files.setUnavailable(ssh ? null : "No file access for " + effective.protocol.label + " connections");
        setState("Connecting to " + describe(effective) + "...", "connecting");
        Label waiting = new Label("Connecting to " + describe(effective) + "...");
        waiting.getStyleClass().add("terminal-message");
        root.setCenter(centered(waiting));
        reconnect.setDisable(true);
        disconnect.setDisable(false);

        FxPrompts prompts = new FxPrompts(owner, profile.name);
        Thread t = new Thread(() -> {
            Connector c = null;
            try {
                c = Connectors.create(effective, prompts, knownHosts, profileLookup);
                c.setInitialSize(120, 32);
                c.open();
                c.startTimers();
                Connector opened = c;
                Platform.runLater(() -> attach(opened));
            } catch (Throwable ex) {
                if (c != null) c.close();
                String msg = ex.getMessage() == null ? ex.toString() : ex.getMessage();
                Platform.runLater(() -> failed(msg));
            }
        }, "jterm-connect-" + profile.name);
        t.setDaemon(true);
        t.start();
    }

    private void attach(Connector c) {
        if (tab.getTabPane() == null) { // tab closed while connecting
            c.close();
            return;
        }
        connector = c;
        connected = true;
        TerminalLook look = TerminalLook.resolve(profile, settings);
        widget = new JediTermFxWidget(120, 32, look.settingsProvider());
        if (look.pasteButton() == Profile.PasteButton.RIGHT) installRightClickPaste(widget);
        widget.setTtyConnector(c);
        widget.addListener(w -> Platform.runLater(() -> {
            if (connector == c) ended("Disconnected");
        }));
        widget.start();
        TerminalKeys.install(widget);
        applyStatsPlacement();
        if (c instanceof jterm.term.SshConnector ssh) {
            files.setSession(ssh.session());
            onFilesAvailable.run();
        }
        root.setCenter(widget.getPane());
        setState("Connected", "connected");
        focus();
    }

    /** PuTTY behaviour: right click pastes the clipboard; Shift+right click still opens the menu. */
    private static void installRightClickPaste(JediTermFxWidget w) {
        w.getPane().addEventFilter(javafx.scene.input.MouseEvent.ANY, e -> {
            if (e.getButton() != javafx.scene.input.MouseButton.SECONDARY || e.isShiftDown()) return;
            if (e.getEventType() == javafx.scene.input.MouseEvent.MOUSE_CLICKED) {
                w.getTerminalPanel().handlePaste();
            }
            if (e.getEventType() == javafx.scene.input.MouseEvent.MOUSE_PRESSED
                    || e.getEventType() == javafx.scene.input.MouseEvent.MOUSE_RELEASED
                    || e.getEventType() == javafx.scene.input.MouseEvent.MOUSE_CLICKED) {
                e.consume();
            }
        });
    }

    private void failed(String message) {
        connected = false;
        Label l = new Label("Connection failed:\n" + message);
        l.getStyleClass().add("terminal-error");
        l.setWrapText(true);
        Button retry = new Button("Reconnect");
        retry.setOnAction(e -> connect());
        javafx.scene.layout.VBox box = new javafx.scene.layout.VBox(12, l, retry);
        box.setAlignment(Pos.CENTER);
        box.setPadding(new Insets(30));
        root.setCenter(box);
        setState("Failed", "failed");
        reconnect.setDisable(false);
        disconnect.setDisable(true);
    }

    private void ended(String message) {
        files.setSession(null);
        onFilesGone.run();
        connected = false;
        setState(message, "disconnected");
        reconnect.setDisable(false);
        disconnect.setDisable(true);
    }

    public void disconnect() {
        closeConnection();
        ended("Disconnected");
    }

    /** Called when the tab is closed. */
    public void close() {
        closeConnection();
        files.close();
    }

    /** The remote files of this connection (shown by the main window under the profile list). */
    FilePanel files() {
        return files;
    }

    /** @param r run when an SSH connection is up (the main window then shows the file panel) */
    void onFilesAvailable(Runnable r) {
        onFilesAvailable = r;
    }

    /** @param r run when the connection ends (the main window then closes the file panel) */
    void onFilesGone(Runnable r) {
        onFilesGone = r;
    }

    /** Connected over SSH: its files can be browsed. */
    boolean hasFiles() {
        return connected && connector instanceof jterm.term.SshConnector;
    }

    private void closeConnection() {
        stopStats();
        boolean had = connector != null;
        files.setSession(null);
        Connector c = connector;
        JediTermFxWidget w = widget;
        connector = null;
        widget = null;
        connected = false;
        if (c != null) c.close();
        if (w != null) {
            try {
                w.close();
            } catch (RuntimeException ignored) {
                // already stopped
            }
        }
        if (had) onFilesGone.run();
    }

    // ---- Host statistics -------------------------------------------------------------------------------------

    /**
     * Starts or stops the statistics poller and puts the widget in the toolbar, after a connection or a change of
     * {@link AppSettings#statsPlacement}. In the status bar placement the main window shows {@link #statsNode()}.
     */
    void applyStatsPlacement() {
        AppSettings.StatsPlacement where = settings.statsPlacement == null
                ? AppSettings.StatsPlacement.OFF : settings.statsPlacement;
        boolean on = where != AppSettings.StatsPlacement.OFF && connector instanceof jterm.term.SshConnector;
        if (!on || (poller != null && pollerInterval != settings.statsIntervalSeconds)) stopStats();
        if (on && poller == null) {
            startStats(((jterm.term.SshConnector) connector).session());
        }
        boolean inToolbar = on && where == AppSettings.StatsPlacement.TOOLBAR;
        if (inToolbar && statsSlot.getChildren().isEmpty()) {
            statsSlot.getChildren().setAll(stats.node());
        } else if (!inToolbar) {
            statsSlot.getChildren().clear();
        }
        statsSlot.setManaged(inToolbar);
        stats.fit(inToolbar ? ((ToolBar) root.getTop()).getWidth() - STATS_RESERVE : Double.MAX_VALUE);
    }

    /** The statistics widget, while the host's statistics are being read. */
    javafx.scene.Node statsNode() {
        return poller == null ? null : stats.node();
    }

    private void startStats(com.jcraft.jsch.Session session) {
        if (session == null) return;
        stats.waiting();
        jterm.term.HostStatsPoller[] self = new jterm.term.HostStatsPoller[1];
        self[0] = new jterm.term.HostStatsPoller(session, settings.statsIntervalSeconds,
                new jterm.term.HostStatsPoller.Listener() {
                    @Override
                    public void stats(jterm.term.HostStats s) {
                        Platform.runLater(() -> {
                            if (poller == self[0]) stats.show(s);
                        });
                    }

                    @Override
                    public void unavailable(String reason) {
                        Platform.runLater(() -> {
                            if (poller == self[0]) stats.unavailable(reason);
                        });
                    }
                });
        poller = self[0];
        pollerInterval = settings.statsIntervalSeconds;
        poller.start();
    }

    private void stopStats() {
        if (poller != null) poller.stop();
        poller = null;
        statsSlot.getChildren().clear();
        statsSlot.setManaged(false);
    }

    public void focus() {
        if (widget != null) Platform.runLater(() -> widget.getPreferredFocusableNode().requestFocus());
    }

    // ---- Commands --------------------------------------------------------------------------------------------

    /** The profile's commands (its own, then its groups'), then the global ones. */
    private List<Command> ownCommands() {
        Profile current = profileLookup.apply(profileId);
        return current == null ? List.of() : current.commands;
    }

    /** Rebuilds the toolbar buttons of the commands marked "show as a button" (after edits, or on connect). */
    public void refreshCommandButtons() {
        commandButtons.getChildren().clear();
        List<Command> all = new java.util.ArrayList<>(ownCommands());
        all.addAll(globalCommands.get());
        for (Command c : all) {
            if (!c.showAsButton) continue;
            Button b = new Button(c + (c.autoPassword ? " 🔑" : ""));
            b.setMaxWidth(220);
            b.setTooltip(new Tooltip(c.text + (c.autoPassword
                    ? "\n\nThe sudo password is typed at the next password prompt." : "")));
            b.setFocusTraversable(false);
            b.setOnAction(e -> runCommand(c));
            b.setDisable(connector == null);
            commandButtons.getChildren().add(b);
        }
    }

    /** Menu entries of the profile's and the global commands (for the tab's right-click menu). */
    List<MenuItem> commandMenuItems() {
        List<MenuItem> items = new java.util.ArrayList<>();
        List<Command> own = ownCommands();
        for (Command c : own) items.add(item(c));
        List<Command> global = globalCommands.get();
        if (!own.isEmpty() && !global.isEmpty()) items.add(new SeparatorMenuItem());
        for (Command c : global) items.add(item(c));
        if (items.isEmpty()) {
            MenuItem none = new MenuItem("No commands: add them in the profile or in Tools > Global commands");
            none.setDisable(true);
            items.add(none);
        }
        return items;
    }

    private MenuItem item(Command c) {
        MenuItem mi = new MenuItem(c.toString() + (c.autoPassword ? "   🔑" : ""));
        mi.setOnAction(e -> runCommand(c));
        mi.setDisable(connector == null);
        return mi;
    }

    /** Sends a predefined command; with auto-password, arms the prompt watcher first. */
    public void runCommand(Command c) {
        Connector conn = connector;
        if (conn == null) return;
        Profile current = profileLookup.apply(profileId) != null ? profileLookup.apply(profileId) : profile;
        if (c.autoPassword) {
            String pw = current.effectiveSudoPassword();
            if (pw.isEmpty()) {
                status.setText("No sudo/login password stored: answer the prompt yourself");
            } else {
                conn.prompts().expect(Pattern.compile(c.promptPattern), pw + "\r",
                        Duration.ofSeconds(Math.max(1, c.promptTimeoutSeconds)),
                        () -> Platform.runLater(() -> status.setText("Password sent for \"" + c + "\"")));
            }
        }
        String text = c.expand(current).replace("\r\n", "\n").replace("\n", "\r");
        conn.writeQuietly(c.appendEnter ? text + "\r" : text);
        focus();
    }

    // ---- Presentation ----------------------------------------------------------------------------------------

    private void setState(String text, String state) {
        status.setText(text);
        light.getStyleClass().setAll("state-light", "state-" + state);
        boolean on = "connected".equals(state);
        commandButtons.getChildren().forEach(b -> b.setDisable(!on));
    }

    private static StackPane centered(javafx.scene.Node n) {
        StackPane p = new StackPane(n);
        p.setPadding(new Insets(30));
        return p;
    }

    static String describe(Profile p) {
        if (p.protocol == Profile.Protocol.SERIAL) return p.serialLine + " (" + p.serialSpeed + " baud)";
        String user = p.username == null || p.username.isBlank() ? "" : p.username + "@";
        String port = p.port == null ? "" : ":" + p.port;
        String host = p.host == null || p.host.isBlank() ? p.baseSession : p.host;
        return p.protocol.label + " " + user + host + port;
    }

}
