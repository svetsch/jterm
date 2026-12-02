package jterm.ui;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.ToolBar;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;
import jterm.model.Command;
import jterm.model.Profile;
import jterm.putty.CommandBuilder;
import jterm.putty.PuttyLauncher;
import jterm.putty.PuttyLocator;
import jterm.putty.SessionMapper;
import jterm.putty.SessionStore;
import jterm.store.AppPaths;
import jterm.store.AppSettings;
import jterm.store.Json;
import jterm.store.ProfileStore;
import jterm.term.Connectors;

import java.awt.Desktop;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/** Main window: profile tree on the left; profile editor and terminal tabs on the right. */
public class MainWindow {

    private final Stage stage;
    private final ProfileStore store;
    private final AppSettings settings;
    private final SessionStore sessions;
    private final PuttyLauncher launcher;
    private final ProfileEditor editor;

    private final TreeView<Object> tree = new TreeView<>();
    private final TextField search = new TextField();
    private final TabPane workspace = new TabPane();
    private final Tab editorTab = new Tab("Profile");
    private final TextArea preview = new TextArea();
    private final Label previewNote = new Label();
    private final Label editorTitle = new Label();
    private final Label status = new Label();
    private final Button saveButton = new Button("Save");
    private final Button revertButton = new Button("Revert");
    private final List<TerminalTab> terminals = new ArrayList<>();

    private Profile current;
    private boolean selecting;
    private final Set<String> collapsedGroups = new HashSet<>();
    private SplitPane split;

    public MainWindow(Stage stage, ProfileStore store, AppSettings settings, SessionStore sessions) {
        this.stage = stage;
        this.store = store;
        this.settings = settings;
        this.sessions = sessions;
        this.launcher = new PuttyLauncher(sessions, settings, id -> store.find(id).orElse(null));
        this.editor = new ProfileEditor(() -> stage, settings);
    }

    public void show() {
        BorderPane root = new BorderPane();
        root.setTop(new VBox(menuBar(), toolBar()));

        // left: search + tree
        search.setPromptText("Search profiles (Ctrl+F)");
        search.textProperty().addListener((o, a, b) -> refreshTree());
        tree.setShowRoot(false);
        tree.setCellFactory(tv -> new ProfileTreeCell());
        tree.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> onTreeSelection(a, b));
        tree.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2 && selectedProfile() != null) {
                open(selectedProfile(), null);
            }
        });
        tree.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER && selectedProfile() != null) open(selectedProfile(), null);
            if (e.getCode() == KeyCode.DELETE && selectedProfile() != null) deleteProfile();
        });
        tree.setContextMenu(treeMenu());
        VBox left = new VBox(6, search, tree);
        left.setPadding(new Insets(6));
        VBox.setVgrow(tree, Priority.ALWAYS);

        // right: editor tab + terminal tabs
        workspace.setTabClosingPolicy(TabPane.TabClosingPolicy.ALL_TABS);
        editorTab.setClosable(false);
        editorTab.setContent(editorPane());
        workspace.getTabs().add(editorTab);
        workspace.getSelectionModel().selectedItemProperty().addListener((o, a, b) ->
                terminals.stream().filter(t -> t.tab() == b).findFirst().ifPresent(TerminalTab::focus));

        split = new SplitPane(left, workspace);
        split.setDividerPositions(settings.dividerPosition);
        SplitPane.setResizableWithParent(left, false);
        root.setCenter(split);

        HBox statusBar = new HBox(status);
        statusBar.getStyleClass().add("status-bar");
        root.setBottom(statusBar);

        editor.onChange(this::onEditorChange);
        saveButton.setOnAction(e -> save());
        revertButton.setOnAction(e -> {
            if (current != null) loadEditor(current);
        });

        Scene scene = new Scene(root, settings.windowWidth, settings.windowHeight);
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.S, KeyCombination.SHORTCUT_DOWN), this::save);
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.N, KeyCombination.SHORTCUT_DOWN), this::newProfile);
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.F, KeyCombination.SHORTCUT_DOWN), search::requestFocus);
        stage.setTitle("jterm " + jterm.BuildInfo.version());
        for (int size : new int[]{16, 32, 64, 256}) {
            var icon = getClass().getResourceAsStream("/jterm/icon-" + size + ".png");
            if (icon != null) stage.getIcons().add(new javafx.scene.image.Image(icon));
        }
        stage.setScene(scene);
        stage.setOnCloseRequest(this::onClose);

        refreshTree();
        List<Profile> all = store.all();
        if (!all.isEmpty()) {
            selectProfile(all.stream().max((a, b) -> Long.compare(a.lastUsed, b.lastUsed)).orElse(all.get(0)).id);
        } else {
            showEditor(false);
        }
        stage.show();
        if (PuttyLocator.findPutty(settings.puttyPath).isEmpty()) {
            setStatus("putty.exe not found: profiles open in jterm terminal tabs (set PuTTY's location in Settings).");
        } else {
            setStatus("Profiles: " + store.vault().file());
        }
    }

    // ================================================================================================================
    // Layout

    private MenuBar menuBar() {
        Menu file = new Menu("_File");
        file.getItems().addAll(
                item("New profile", "Ctrl+N", this::newProfile),
                item("Import PuTTY sessions...", null, this::importSessions),
                new SeparatorMenuItem(),
                item("Save", "Ctrl+S", this::save),
                item("Change master password...", null, this::changeMasterPassword),
                item("Settings...", null, this::editSettings),
                new SeparatorMenuItem(),
                item("Exit", null, () -> stage.fireEvent(new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST))));
        Menu profile = new Menu("_Profile");
        profile.getItems().addAll(
                item("Open in terminal tab", null, () -> open(selectedProfile(), Profile.RunMode.TERMINAL)),
                item("Open in PuTTY", null, () -> open(selectedProfile(), Profile.RunMode.PUTTY)),
                new SeparatorMenuItem(),
                item("Duplicate", null, this::duplicateProfile),
                item("Delete", null, this::deleteProfile),
                new SeparatorMenuItem(),
                item("Export as PuTTY saved session...", null, this::exportProfile));
        Menu tools = new Menu("_Tools");
        tools.getItems().addAll(
                item("Global commands...", null, this::editGlobalCommands),
                new SeparatorMenuItem(),
                item("PuTTY configuration", null, () -> tool("putty.exe")),
                item("Pageant", null, () -> tool("pageant.exe")),
                item("PuTTYgen", null, () -> tool("puttygen.exe")),
                new SeparatorMenuItem(),
                item("Remove generated PuTTY sessions", null, this::removeGeneratedSessions),
                item("Open data folder", null, this::openDataFolder));
        Menu help = new Menu("_Help");
        help.getItems().add(item("About jterm", null, () -> Dialogs.about(stage, store.vault().file())));
        return new MenuBar(file, profile, tools, help);
    }

    private ToolBar toolBar() {
        Button newB = new Button("New");
        newB.setOnAction(e -> newProfile());
        Button dup = new Button("Duplicate");
        dup.setOnAction(e -> duplicateProfile());
        Button del = new Button("Delete");
        del.setOnAction(e -> deleteProfile());
        Button openTab = new Button("Open in tab");
        openTab.getStyleClass().add("accent");
        openTab.setTooltip(new Tooltip("Connect in a jterm terminal tab (no PuTTY needed)"));
        openTab.setOnAction(e -> open(selectedProfile(), Profile.RunMode.TERMINAL));
        Button openPutty = new Button("Open in PuTTY");
        openPutty.setOnAction(e -> open(selectedProfile(), Profile.RunMode.PUTTY));
        Button importB = new Button("Import PuTTY sessions");
        importB.setOnAction(e -> importSessions());
        for (Button b : List.of(dup, del, openTab, openPutty)) {
            b.disableProperty().bind(tree.getSelectionModel().selectedItemProperty().isNull());
        }
        return new ToolBar(newB, dup, del, new javafx.scene.control.Separator(), openTab, openPutty,
                new javafx.scene.control.Separator(), importB);
    }

    private BorderPane editorPane() {
        editorTitle.getStyleClass().add("editor-title");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button openTab = new Button("Open in tab");
        openTab.getStyleClass().add("accent");
        openTab.setOnAction(e -> open(current, Profile.RunMode.TERMINAL));
        Button openPutty = new Button("Open in PuTTY");
        openPutty.setOnAction(e -> open(current, Profile.RunMode.PUTTY));
        HBox header = new HBox(8, editorTitle, spacer, revertButton, saveButton, openTab, openPutty);
        header.getStyleClass().add("editor-header");

        preview.setEditable(false);
        preview.setWrapText(true);
        preview.setPrefRowCount(3);
        preview.getStyleClass().add("preview");
        previewNote.getStyleClass().add("help-text");
        previewNote.setWrapText(true);
        Label previewLabel = new Label("PuTTY command line");
        previewLabel.getStyleClass().add("section-header");
        VBox bottom = new VBox(4, previewLabel, preview, previewNote);
        bottom.setPadding(new Insets(6, 10, 8, 10));

        BorderPane pane = new BorderPane();
        pane.setTop(header);
        pane.setCenter(editor.node());
        pane.setBottom(bottom);
        return pane;
    }

    private ContextMenu treeMenu() {
        return new ContextMenu(
                item("Open in terminal tab", null, () -> open(selectedProfile(), Profile.RunMode.TERMINAL)),
                item("Open in PuTTY", null, () -> open(selectedProfile(), Profile.RunMode.PUTTY)),
                new SeparatorMenuItem(),
                item("New profile", null, this::newProfile),
                item("Duplicate", null, this::duplicateProfile),
                item("Delete", null, this::deleteProfile),
                new SeparatorMenuItem(),
                item("Export as PuTTY saved session...", null, this::exportProfile));
    }

    private static MenuItem item(String text, String accelerator, Runnable action) {
        MenuItem mi = new MenuItem(text);
        if (accelerator != null) mi.setAccelerator(KeyCombination.keyCombination(accelerator.replace("Ctrl", "Shortcut")));
        mi.setOnAction(e -> action.run());
        return mi;
    }

    // ================================================================================================================
    // Tree

    private void refreshTree() {
        String selectedId = current == null ? null : current.id;
        String q = search.getText() == null ? "" : search.getText().trim().toLowerCase(Locale.ROOT);
        Map<String, List<Profile>> byGroup = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Profile p : store.all()) {
            if (!q.isEmpty() && !matches(p, q)) continue;
            byGroup.computeIfAbsent(p.group == null ? "" : p.group, k -> new ArrayList<>()).add(p);
        }
        TreeItem<Object> root = new TreeItem<>("root");
        List<Profile> ungrouped = byGroup.remove("");
        for (Map.Entry<String, List<Profile>> e : byGroup.entrySet()) {
            TreeItem<Object> g = new TreeItem<>(e.getKey());
            g.setExpanded(!q.isEmpty() || !collapsedGroups.contains(e.getKey()));
            g.expandedProperty().addListener((o, a, b) -> {
                if (b) collapsedGroups.remove(e.getKey());
                else collapsedGroups.add(e.getKey());
            });
            e.getValue().stream().sorted((a, b) -> a.name.compareToIgnoreCase(b.name))
                    .forEach(p -> g.getChildren().add(new TreeItem<>(p)));
            root.getChildren().add(g);
        }
        if (ungrouped != null) {
            ungrouped.stream().sorted((a, b) -> a.name.compareToIgnoreCase(b.name))
                    .forEach(p -> root.getChildren().add(new TreeItem<>(p)));
        }
        selecting = true;
        try {
            tree.setRoot(root);
            if (selectedId != null) findItem(root, selectedId).ifPresent(i -> tree.getSelectionModel().select(i));
        } finally {
            selecting = false;
        }
    }

    private static boolean matches(Profile p, String q) {
        return (p.name + " " + p.host + " " + p.username + " " + p.group + " " + p.baseSession + " " + p.notes)
                .toLowerCase(Locale.ROOT).contains(q);
    }

    private java.util.Optional<TreeItem<Object>> findItem(TreeItem<Object> node, String id) {
        if (node.getValue() instanceof Profile p && p.id.equals(id)) return java.util.Optional.of(node);
        for (TreeItem<Object> c : node.getChildren()) {
            var r = findItem(c, id);
            if (r.isPresent()) return r;
        }
        return java.util.Optional.empty();
    }

    private Profile selectedProfile() {
        TreeItem<Object> i = tree.getSelectionModel().getSelectedItem();
        return i != null && i.getValue() instanceof Profile p ? p : null;
    }

    private void selectProfile(String id) {
        if (tree.getRoot() == null) return;
        findItem(tree.getRoot(), id).ifPresent(i -> {
            tree.getSelectionModel().select(i);
            tree.scrollTo(Math.max(0, tree.getRow(i) - 3));
        });
    }

    private void onTreeSelection(TreeItem<Object> previous, TreeItem<Object> next) {
        if (selecting) return;
        Profile p = next != null && next.getValue() instanceof Profile pr ? pr : null;
        if (p == null || (current != null && p.id.equals(current.id))) return;
        if (!confirmLeave()) {
            selecting = true;
            Platform.runLater(() -> {
                tree.getSelectionModel().select(previous);
                selecting = false;
            });
            return;
        }
        loadEditor(p);
        workspace.getSelectionModel().select(editorTab);
    }

    /** @return true when the editor may switch to another profile */
    private boolean confirmLeave() {
        if (current == null || !editor.isDirty()) return true;
        ButtonType r = Dialogs.unsavedChanges(stage, current.name);
        if (r == ButtonType.YES) return save();
        return r == ButtonType.NO;
    }

    private class ProfileTreeCell extends TreeCell<Object> {
        @Override
        protected void updateItem(Object item, boolean empty) {
            super.updateItem(item, empty);
            getStyleClass().removeAll("group-cell", "profile-cell");
            if (empty || item == null) {
                setText(null);
                setGraphic(null);
                setTooltip(null);
            } else if (item instanceof Profile p) {
                getStyleClass().add("profile-cell");
                Label name = new Label(p.name);
                String target = p.protocol == Profile.Protocol.SERIAL ? p.serialLine
                        : (p.username.isBlank() ? "" : p.username + "@") + (p.host.isBlank() ? p.baseSession : p.host);
                Label detail = new Label(target);
                detail.getStyleClass().add("tree-detail");
                Label proto = new Label(p.protocol.label);
                proto.getStyleClass().addAll("protocol-badge", "protocol-" + p.protocol.name().toLowerCase(Locale.ROOT));
                HBox box = new HBox(6, proto, name, detail);
                setText(null);
                setGraphic(box);
                setTooltip(new Tooltip(TerminalTab.describe(p) + (p.notes.isBlank() ? "" : "\n\n" + p.notes)));
            } else {
                getStyleClass().add("group-cell");
                setText(item.toString());
                setGraphic(null);
                setTooltip(null);
            }
        }
    }

    // ================================================================================================================
    // Editor

    private void loadEditor(Profile p) {
        current = p;
        editor.load(p);
        editor.setAvailableProfiles(store.all(), store.groups(), sessionNames());
        showEditor(true);
        onEditorChange();
    }

    private void showEditor(boolean has) {
        editorTab.getContent().setDisable(!has);
        if (!has) {
            editorTitle.setText("No profile: create one with New, or import your PuTTY sessions");
            preview.clear();
        }
    }

    private List<String> sessionNames() {
        try {
            return sessions.list().stream()
                    .filter(n -> !n.startsWith(settings.generatedSessionPrefix)).toList();
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    private void onEditorChange() {
        if (current == null) return;
        boolean dirty = editor.isDirty();
        editorTitle.setText(current.name + (dirty ? "  •  modified" : ""));
        editorTab.setText(dirty ? "Profile *" : "Profile");
        saveButton.setDisable(!dirty);
        revertButton.setDisable(!dirty);
        Profile p = editor.read();
        try {
            preview.setText(CommandBuilder.toDisplayString(launcher.preview(p, p.password)));
            List<String> generated = launcher.generatedSessionsFor(p);
            previewNote.setText(generated.isEmpty() ? ""
                    : "PuTTY mode also writes the saved session(s) " + String.join(", ", generated)
                    + " (settings PuTTY only reads from saved sessions). The password is passed through a "
                    + "temporary file, never on the command line.");
        } catch (RuntimeException e) {
            preview.setText("(" + e.getMessage() + ")");
        }
    }

    /** @return true when saved (or nothing to save) */
    private boolean save() {
        if (current == null) return true;
        List<String> errors = editor.validate();
        if (!errors.isEmpty()) {
            Dialogs.message(stage, Alert.AlertType.WARNING, "Cannot save the profile", String.join("\n", errors));
            return false;
        }
        Profile edited = editor.read();
        store.put(edited);
        if (!persist()) return false;
        current = edited;
        editor.load(edited);
        editor.setAvailableProfiles(store.all(), store.groups(), sessionNames());
        refreshTree();
        onEditorChange();
        setStatus("Saved \"" + edited.name + "\"");
        return true;
    }

    private boolean persist() {
        try {
            store.save();
            return true;
        } catch (IOException e) {
            Dialogs.error(stage, "Cannot save the profiles", e);
            return false;
        }
    }

    // ================================================================================================================
    // Actions

    private void newProfile() {
        if (!confirmLeave()) return;
        Profile p = new Profile();
        Profile sel = selectedProfile();
        TreeItem<Object> item = tree.getSelectionModel().getSelectedItem();
        if (sel != null) p.group = sel.group;
        else if (item != null && item.getValue() instanceof String g) p.group = g;
        p.name = uniqueName("New profile");
        store.put(p);
        persist();
        current = null;
        refreshTree();
        selectProfile(p.id);
        workspace.getSelectionModel().select(editorTab);
        editor.focusName();
    }

    private void duplicateProfile() {
        Profile src = selectedProfile();
        if (src == null || !confirmLeave()) return;
        Profile copy = Json.copy(src, Profile.class);
        copy.id = java.util.UUID.randomUUID().toString();
        copy.name = uniqueName(src.name + " (copy)");
        copy.lastUsed = 0;
        copy.commands.forEach(c -> c.id = java.util.UUID.randomUUID().toString());
        store.put(copy);
        persist();
        refreshTree();
        selectProfile(copy.id);
        editor.focusName();
    }

    private void deleteProfile() {
        Profile p = selectedProfile();
        if (p == null) return;
        List<String> users = store.all().stream().filter(o -> p.id.equals(o.jumpProfileId)).map(o -> o.name).toList();
        String extra = users.isEmpty() ? "" : "\n\nIt is the jump host of: " + String.join(", ", users)
                + ". Those profiles will connect without it.";
        if (!Dialogs.confirm(stage, "Delete \"" + p.name + "\"?", "This cannot be undone." + extra)) return;
        store.remove(p.id);
        for (Profile o : store.all()) {
            if (p.id.equals(o.jumpProfileId)) o.jumpProfileId = null;
        }
        try {
            launcher.deleteGeneratedSessions(p);
        } catch (RuntimeException e) {
            // registry not available
        }
        persist();
        current = null;
        refreshTree();
        List<Profile> all = store.all();
        if (all.isEmpty()) showEditor(false);
        else selectProfile(all.get(0).id);
        setStatus("Deleted \"" + p.name + "\"");
    }

    /**
     * Opens the profile. @param mode TERMINAL, PUTTY, or null for the profile's / application's default
     */
    private void open(Profile p, Profile.RunMode mode) {
        if (p == null) return;
        if (current != null && current.id.equals(p.id) && editor.isDirty()) {
            if (!save()) return;
            p = current;
        }
        Profile.RunMode m = mode != null ? mode : p.runMode != Profile.RunMode.DEFAULT ? p.runMode
                : settings.defaultRunMode == Profile.RunMode.DEFAULT ? Profile.RunMode.TERMINAL : settings.defaultRunMode;
        if (m == Profile.RunMode.TERMINAL && !Connectors.supports(p.protocol)) {
            setStatus(p.protocol.label + " needs PuTTY: opening in PuTTY");
            m = Profile.RunMode.PUTTY;
        }
        if (m == Profile.RunMode.PUTTY && PuttyLocator.findPutty(settings.puttyPath).isEmpty()
                && Connectors.supports(p.protocol)) {
            setStatus("putty.exe not found: opening in a terminal tab");
            m = Profile.RunMode.TERMINAL;
        }
        p.lastUsed = System.currentTimeMillis();
        persist();
        if (m == Profile.RunMode.PUTTY) {
            try {
                launcher.launch(p);
                setStatus("Started PuTTY for \"" + p.name + "\"");
            } catch (Exception e) {
                Dialogs.error(stage, "Cannot start PuTTY for \"" + p.name + "\"", e);
            }
        } else {
            openTerminal(p);
        }
    }

    private void openTerminal(Profile p) {
        TerminalTab t = new TerminalTab(p, id -> store.find(id).orElse(null),
                prof -> Connectors.withBaseSession(prof, sessions), store::globalCommands, settings,
                AppPaths.knownHostsFile(), () -> stage);
        terminals.add(t);
        t.tab().setOnCloseRequest(e -> {
            if (t.isConnected() && !Dialogs.confirm(stage, "Close \"" + p.name + "\"?",
                    "The connection will be closed.")) {
                e.consume();
            }
        });
        t.tab().setOnClosed(e -> {
            t.close();
            terminals.remove(t);
        });
        workspace.getTabs().add(t.tab());
        workspace.getSelectionModel().select(t.tab());
        t.connect();
    }

    private void importSessions() {
        List<String> names;
        try {
            names = sessionNames().stream().filter(n -> !n.equals(SessionStore.DEFAULT_SETTINGS)).toList();
        } catch (RuntimeException e) {
            Dialogs.error(stage, "Cannot read PuTTY sessions", e);
            return;
        }
        Set<String> already = store.all().stream().map(p -> p.baseSession).filter(s -> s != null && !s.isBlank())
                .collect(Collectors.toSet());
        Dialogs.chooseSessions(stage, names, already).ifPresent(chosen -> {
            String lastId = null;
            for (String name : chosen) {
                Profile p = SessionMapper.fromSession(name, sessions.read(name));
                p.name = uniqueName(name);
                store.put(p);
                lastId = p.id;
            }
            persist();
            refreshTree();
            if (lastId != null && confirmLeave()) selectProfile(lastId);
            setStatus("Imported " + chosen.size() + " PuTTY session(s)");
        });
    }

    private void exportProfile() {
        Profile p = selectedProfile();
        if (p == null) return;
        TextInputDialog d = new TextInputDialog(p.name);
        d.initOwner(stage);
        d.setTitle("Export as PuTTY saved session");
        d.setHeaderText("Write \"" + p.name + "\" as a PuTTY saved session.\n"
                + "The login password is not exported (PuTTY never stores it).");
        d.setContentText("Session name:");
        d.showAndWait().map(String::trim).filter(s -> !s.isEmpty()).ifPresent(name -> {
            if (sessions.exists(name) && !Dialogs.confirm(stage, "Replace the PuTTY session \"" + name + "\"?",
                    "A saved session with this name already exists.")) {
                return;
            }
            try {
                launcher.exportAsSession(p, name);
                setStatus("Exported to PuTTY session \"" + name + "\"");
                editor.setAvailableProfiles(store.all(), store.groups(), sessionNames());
            } catch (RuntimeException e) {
                Dialogs.error(stage, "Cannot write the PuTTY session", e);
            }
        });
    }

    private void editGlobalCommands() {
        CommandListEditor cmds = new CommandListEditor();
        cmds.setCommands(store.globalCommands());
        javafx.scene.control.Dialog<ButtonType> d = new javafx.scene.control.Dialog<>();
        d.initOwner(stage);
        d.setTitle("Global commands");
        d.setHeaderText("Commands available in every terminal tab (Commands menu).\n"
                + "\"Auto password\" types the profile's sudo password at the next password prompt.");
        d.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        VBox box = new VBox(cmds.node());
        box.setPrefWidth(760);
        d.getDialogPane().setContent(box);
        d.setResizable(true);
        if (d.showAndWait().filter(b -> b == ButtonType.OK).isPresent()) {
            List<Command> list = cmds.getCommands();
            store.setGlobalCommands(list);
            if (persist()) setStatus("Saved " + list.size() + " global command(s)");
        }
    }

    private void changeMasterPassword() {
        UnlockDialog.newPassword(stage, "Change master password",
                "Choose a new master password for " + store.vault().file()).ifPresent(pw -> {
            try {
                store.changePassword(pw);
                setStatus("Master password changed");
            } catch (Exception e) {
                Dialogs.error(stage, "Cannot change the master password", e);
            } finally {
                java.util.Arrays.fill(pw, '\0');
            }
        });
    }

    private void editSettings() {
        if (Dialogs.settings(stage, settings)) {
            saveSettings();
            UiTheme.refresh();
            editor.refreshAppearance();
            onEditorChange();
        }
    }

    private void tool(String exe) {
        try {
            launcher.startTool(exe);
        } catch (IOException e) {
            Dialogs.error(stage, "Cannot start " + exe, e);
        }
    }

    private void removeGeneratedSessions() {
        if (!Dialogs.confirm(stage, "Remove generated PuTTY sessions?",
                "Deletes the saved sessions named \"" + settings.generatedSessionPrefix
                        + "...\" that jterm wrote for PuTTY mode. They are recreated on the next PuTTY launch.")) {
            return;
        }
        int n = launcher.deleteAllGeneratedSessions();
        setStatus("Removed " + n + " generated PuTTY session(s)");
    }

    private void openDataFolder() {
        try {
            Desktop.getDesktop().open(AppPaths.dataDir().toFile());
        } catch (Exception e) {
            Dialogs.error(stage, "Cannot open " + AppPaths.dataDir(), e);
        }
    }

    private String uniqueName(String base) {
        Set<String> names = store.all().stream().map(p -> p.name.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        if (!names.contains(base.toLowerCase(Locale.ROOT))) return base;
        for (int i = 2; ; i++) {
            String n = base + " " + i;
            if (!names.contains(n.toLowerCase(Locale.ROOT))) return n;
        }
    }

    private void setStatus(String text) {
        status.setText(text);
    }

    // ================================================================================================================
    // Closing

    private void onClose(WindowEvent e) {
        if (!confirmLeave()) {
            e.consume();
            return;
        }
        long open = terminals.stream().filter(TerminalTab::isConnected).count();
        if (open > 0 && !Dialogs.confirm(stage, "Exit jterm?", open + " terminal connection(s) will be closed.")) {
            e.consume();
            return;
        }
        new ArrayList<>(terminals).forEach(TerminalTab::close);
        saveSettings();
    }

    private void saveSettings() {
        settings.windowWidth = stage.getWidth();
        settings.windowHeight = stage.getHeight();
        if (split != null && split.getDividers().size() > 0) settings.dividerPosition = split.getDividerPositions()[0];
        try {
            settings.save(AppPaths.settingsFile());
        } catch (IOException ex) {
            System.err.println("Cannot save settings: " + ex.getMessage());
        }
    }
}
