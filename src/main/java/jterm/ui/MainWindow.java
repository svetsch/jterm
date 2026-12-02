package jterm.ui;

import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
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
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.DataFormat;
import javafx.scene.input.Dragboard;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.MouseButton;
import javafx.scene.input.TransferMode;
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
import jterm.store.Inheritance;
import jterm.store.Json;
import jterm.store.ProfileStore;
import jterm.term.Connectors;

import java.awt.Desktop;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Main window: the tree of groups and profiles on the left; the profile (or group) editor and the terminal tabs
 * on the right.
 */
public class MainWindow {

    /** A group in the tree (groups are stored as {@link Profile} objects holding their settings). */
    private record GroupNode(Profile group) {
        @Override
        public String toString() {
            return group.name;
        }
    }

    private static final DataFormat DRAGGED_ID = new DataFormat("application/x-jterm-tree-node");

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
    private final Button headerOpenTab = new Button("Open in tab");
    private final Button headerOpenPutty = new Button("Open in PuTTY");
    private final VBox previewBox = new VBox(4);
    private final List<TerminalTab> terminals = new ArrayList<>();

    /** The profile or group shown in the editor (the stored object). */
    private Profile current;
    private boolean currentIsGroup;
    private boolean selecting;
    private final Set<String> collapsedGroups = new HashSet<>();
    private SplitPane split;

    public MainWindow(Stage stage, ProfileStore store, AppSettings settings, SessionStore sessions) {
        this.stage = stage;
        this.store = store;
        this.settings = settings;
        this.sessions = sessions;
        this.launcher = new PuttyLauncher(sessions, settings, store::resolved);
        this.editor = new ProfileEditor(() -> stage, settings, store);
        editor.onManageUsers(this::manageUsers);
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
            if (e.getCode() == KeyCode.DELETE && tree.getSelectionModel().getSelectedItem() != null) deleteSelected();
        });
        tree.setContextMenu(treeMenu());
        VBox left = new VBox(6, search, tree);
        left.setPadding(new Insets(6));
        VBox.setVgrow(tree, Priority.ALWAYS);

        // right: editor tab + terminal tabs
        workspace.setTabClosingPolicy(TabPane.TabClosingPolicy.ALL_TABS);
        // connection tabs can be dragged to another position
        workspace.setTabDragPolicy(TabPane.TabDragPolicy.REORDER);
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
            if (current != null) loadEditor(current, currentIsGroup);
        });

        Scene scene = new Scene(root, settings.windowWidth, settings.windowHeight);
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.S, KeyCombination.SHORTCUT_DOWN), this::save);
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.N, KeyCombination.SHORTCUT_DOWN), this::newProfile);
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.G, KeyCombination.SHORTCUT_DOWN), this::newGroup);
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
            select(all.stream().max((a, b) -> Long.compare(a.lastUsed, b.lastUsed)).orElse(all.get(0)).id);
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
                item("New group", "Ctrl+G", this::newGroup),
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
                item("Delete", null, this::deleteSelected),
                new SeparatorMenuItem(),
                item("Export as PuTTY saved session...", null, this::exportProfile));
        Menu tools = new Menu("_Tools");
        tools.getItems().addAll(
                item("Users...", null, this::manageUsers),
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
        newB.setTooltip(new Tooltip("New profile in the selected group (Ctrl+N)"));
        newB.setOnAction(e -> newProfile());
        Button newG = new Button("New group");
        newG.setTooltip(new Tooltip("New group in the selected group (Ctrl+G)"));
        newG.setOnAction(e -> newGroup());
        Button dup = new Button("Duplicate");
        dup.setOnAction(e -> duplicateProfile());
        Button del = new Button("Delete");
        del.setOnAction(e -> deleteSelected());
        Button openTab = new Button("Open in tab");
        openTab.getStyleClass().add("accent");
        openTab.setTooltip(new Tooltip("Connect in a jterm terminal tab (no PuTTY needed)"));
        openTab.setOnAction(e -> open(selectedProfile(), Profile.RunMode.TERMINAL));
        Button openPutty = new Button("Open in PuTTY");
        openPutty.setOnAction(e -> open(selectedProfile(), Profile.RunMode.PUTTY));
        Button importB = new Button("Import PuTTY sessions");
        importB.setOnAction(e -> importSessions());
        BooleanBinding noProfile = Bindings.createBooleanBinding(() -> selectedProfile() == null,
                tree.getSelectionModel().selectedItemProperty());
        for (Button b : List.of(dup, openTab, openPutty)) b.disableProperty().bind(noProfile);
        del.disableProperty().bind(tree.getSelectionModel().selectedItemProperty().isNull());
        return new ToolBar(newB, newG, dup, del, new javafx.scene.control.Separator(), openTab, openPutty,
                new javafx.scene.control.Separator(), importB);
    }

    private BorderPane editorPane() {
        editorTitle.getStyleClass().add("editor-title");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        headerOpenTab.getStyleClass().add("accent");
        headerOpenTab.setOnAction(e -> open(current, Profile.RunMode.TERMINAL));
        headerOpenPutty.setOnAction(e -> open(current, Profile.RunMode.PUTTY));
        HBox header = new HBox(8, editorTitle, spacer, revertButton, saveButton, headerOpenTab, headerOpenPutty);
        header.getStyleClass().add("editor-header");

        preview.setEditable(false);
        preview.setWrapText(true);
        preview.setPrefRowCount(3);
        preview.getStyleClass().add("preview");
        previewNote.getStyleClass().add("help-text");
        previewNote.setWrapText(true);
        Label previewLabel = new Label("PuTTY command line");
        previewLabel.getStyleClass().add("section-header");
        previewBox.getChildren().setAll(previewLabel, preview, previewNote);
        previewBox.setPadding(new Insets(6, 10, 8, 10));
        previewBox.managedProperty().bind(previewBox.visibleProperty());

        BorderPane pane = new BorderPane();
        pane.setTop(header);
        pane.setCenter(editor.node());
        pane.setBottom(previewBox);
        return pane;
    }

    private ContextMenu treeMenu() {
        return new ContextMenu(
                item("Open in terminal tab", null, () -> open(selectedProfile(), Profile.RunMode.TERMINAL)),
                item("Open in PuTTY", null, () -> open(selectedProfile(), Profile.RunMode.PUTTY)),
                new SeparatorMenuItem(),
                item("New profile", null, this::newProfile),
                item("New group", null, this::newGroup),
                item("Duplicate", null, this::duplicateProfile),
                item("Delete", null, this::deleteSelected),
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
        TreeItem<Object> root = new TreeItem<>("root");
        root.getChildren().setAll(children(null, q, new HashSet<>()));
        selecting = true;
        try {
            tree.setRoot(root);
            if (selectedId != null) findItem(root, selectedId).ifPresent(i -> tree.getSelectionModel().select(i));
        } finally {
            selecting = false;
        }
    }

    /** Tree items of a group's sub-groups then profiles, filtered by the search text. */
    private List<TreeItem<Object>> children(String groupId, String q, Set<String> seen) {
        List<TreeItem<Object>> items = new ArrayList<>();
        store.groups().stream().filter(g -> java.util.Objects.equals(g.groupId, groupId) && seen.add(g.id))
                .sorted((a, b) -> a.name.compareToIgnoreCase(b.name))
                .forEach(g -> {
                    List<TreeItem<Object>> sub = children(g.id, q, seen);
                    if (!q.isEmpty() && sub.isEmpty() && !g.name.toLowerCase(Locale.ROOT).contains(q)) return;
                    TreeItem<Object> item = new TreeItem<>(new GroupNode(g));
                    item.getChildren().setAll(sub);
                    item.setExpanded(!q.isEmpty() || !collapsedGroups.contains(g.id));
                    item.expandedProperty().addListener((o, a, b) -> {
                        if (b) collapsedGroups.remove(g.id);
                        else collapsedGroups.add(g.id);
                    });
                    items.add(item);
                });
        store.all().stream().filter(p -> java.util.Objects.equals(p.groupId, groupId) || (groupId == null
                        && !store.isGroup(p.groupId)))
                .filter(p -> q.isEmpty() || matches(p, q))
                .sorted((a, b) -> a.name.compareToIgnoreCase(b.name))
                .forEach(p -> items.add(new TreeItem<>(p)));
        return items;
    }

    private boolean matches(Profile p, String q) {
        Profile r = store.resolve(p);
        return (r.name + " " + r.host + " " + r.username + " " + store.groupPath(p.groupId) + " " + r.baseSession
                + " " + r.notes).toLowerCase(Locale.ROOT).contains(q);
    }

    private Optional<TreeItem<Object>> findItem(TreeItem<Object> node, String id) {
        if (id.equals(idOf(node.getValue()))) return Optional.of(node);
        for (TreeItem<Object> c : node.getChildren()) {
            var r = findItem(c, id);
            if (r.isPresent()) return r;
        }
        return Optional.empty();
    }

    private static String idOf(Object treeValue) {
        if (treeValue instanceof Profile p) return p.id;
        if (treeValue instanceof GroupNode g) return g.group().id;
        return null;
    }

    private Profile selectedProfile() {
        TreeItem<Object> i = tree.getSelectionModel().getSelectedItem();
        return i != null && i.getValue() instanceof Profile p ? p : null;
    }

    private Profile selectedGroup() {
        TreeItem<Object> i = tree.getSelectionModel().getSelectedItem();
        return i != null && i.getValue() instanceof GroupNode g ? g.group() : null;
    }

    /** The group new items go into: the selected group, or the selected profile's group. */
    private String targetGroupId() {
        if (selectedGroup() != null) return selectedGroup().id;
        if (selectedProfile() != null && store.isGroup(selectedProfile().groupId)) return selectedProfile().groupId;
        return null;
    }

    private void select(String id) {
        if (tree.getRoot() == null) return;
        findItem(tree.getRoot(), id).ifPresent(i -> {
            tree.getSelectionModel().select(i);
            tree.scrollTo(Math.max(0, tree.getRow(i) - 3));
        });
    }

    private void onTreeSelection(TreeItem<Object> previous, TreeItem<Object> next) {
        if (selecting || next == null) return;
        Object v = next.getValue();
        Profile p = v instanceof Profile pr ? pr : v instanceof GroupNode g ? g.group() : null;
        if (p == null || (current != null && p.id.equals(current.id))) return;
        if (!confirmLeave()) {
            selecting = true;
            Platform.runLater(() -> {
                tree.getSelectionModel().select(previous);
                selecting = false;
            });
            return;
        }
        loadEditor(p, v instanceof GroupNode);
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

        ProfileTreeCell() {
            setOnDragDetected(e -> {
                String id = idOf(getItem());
                if (id == null) return;
                Dragboard db = startDragAndDrop(TransferMode.MOVE);
                ClipboardContent c = new ClipboardContent();
                c.put(DRAGGED_ID, id);
                db.setContent(c);
                e.consume();
            });
            setOnDragOver(e -> {
                if (e.getDragboard().getContent(DRAGGED_ID) instanceof String id && canMove(id, dropGroupId())) {
                    e.acceptTransferModes(TransferMode.MOVE);
                }
                e.consume();
            });
            setOnDragDropped(e -> {
                boolean done = e.getDragboard().getContent(DRAGGED_ID) instanceof String id && move(id, dropGroupId());
                e.setDropCompleted(done);
                e.consume();
            });
        }

        /** Dropping on a group moves into it; on a profile, next to it; on empty space, to the top level. */
        private String dropGroupId() {
            Object item = isEmpty() ? null : getItem();
            if (item instanceof GroupNode g) return g.group().id;
            if (item instanceof Profile p && store.isGroup(p.groupId)) return p.groupId;
            return null;
        }

        @Override
        protected void updateItem(Object item, boolean empty) {
            super.updateItem(item, empty);
            getStyleClass().removeAll("group-cell", "profile-cell");
            if (empty || item == null) {
                setText(null);
                setGraphic(null);
                setTooltip(null);
            } else if (item instanceof Profile stored) {
                Profile p = store.resolve(stored);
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
            } else if (item instanceof GroupNode node) {
                Profile g = node.group();
                getStyleClass().add("group-cell");
                List<String> set = Inheritance.optionNames().stream().filter(o -> Inheritance.isSet(g, o)).toList();
                Label name = new Label(g.name);
                Label detail = new Label(set.isEmpty() ? "" : set.size() + " setting" + (set.size() == 1 ? "" : "s"));
                detail.getStyleClass().add("tree-detail");
                setText(null);
                setGraphic(new HBox(6, name, detail));
                setTooltip(new Tooltip("Group " + store.groupPath(g.id)
                        + (set.isEmpty() ? "\nNo settings: profiles inside use their own options."
                        : "\nSettings inherited by the profiles inside: " + String.join(", ", set))
                        + (g.notes == null || g.notes.isBlank() ? "" : "\n\n" + g.notes)));
            } else {
                setText(item.toString());
                setGraphic(null);
                setTooltip(null);
            }
        }
    }

    private boolean canMove(String id, String targetGroupId) {
        Profile p = store.find(id).orElse(null);
        if (p != null) return !java.util.Objects.equals(p.groupId, targetGroupId);
        Profile g = store.findGroup(id).orElse(null);
        if (g == null || java.util.Objects.equals(g.groupId, targetGroupId)) return false;
        return targetGroupId == null || (!targetGroupId.equals(id) && !store.descendantGroupIds(id).contains(targetGroupId));
    }

    /** Moves a profile or group into another group (null = top level). */
    private boolean move(String id, String targetGroupId) {
        if (!canMove(id, targetGroupId) || !confirmLeave()) return false;
        Profile p = store.find(id).orElse(null);
        boolean isGroup = p == null;
        if (isGroup) p = store.findGroup(id).orElse(null);
        if (p == null) return false;
        p.groupId = targetGroupId;
        if (isGroup) store.putGroup(p);
        persist();
        String shown = current == null ? null : current.id;
        current = null;
        refreshTree();
        if (shown != null) select(shown);
        setStatus("Moved \"" + p.name + "\" to " + (targetGroupId == null ? "the top level" : store.groupPath(targetGroupId)));
        return true;
    }

    // ================================================================================================================
    // Editor

    private void loadEditor(Profile p, boolean group) {
        current = p;
        currentIsGroup = group;
        editor.setPuttySessions(sessionNames());
        editor.load(p, group);
        previewBox.setVisible(!group);
        headerOpenTab.setDisable(group);
        headerOpenPutty.setDisable(group);
        editorTab.setText(group ? "Group" : "Profile");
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
        Profile p = editor.read();
        String title = currentIsGroup ? "Group: " + pathOf(p) : p.name;
        editorTitle.setText(title + (dirty ? "  •  modified" : ""));
        editorTab.setText((currentIsGroup ? "Group" : "Profile") + (dirty ? " *" : ""));
        saveButton.setDisable(!dirty);
        revertButton.setDisable(!dirty);
        if (currentIsGroup) return;
        try {
            Profile r = store.resolve(p);
            preview.setText(CommandBuilder.toDisplayString(launcher.preview(r, r.password)));
            List<String> generated = launcher.generatedSessionsFor(r);
            previewNote.setText(generated.isEmpty() ? ""
                    : "PuTTY mode also writes the saved session(s) " + String.join(", ", generated)
                    + " (settings PuTTY only reads from saved sessions). The password is passed through a "
                    + "temporary file, never on the command line.");
        } catch (RuntimeException e) {
            preview.setText("(" + e.getMessage() + ")");
        }
    }

    private String pathOf(Profile group) {
        String parent = store.groupPath(group.groupId);
        return parent.isEmpty() ? group.name : parent + " / " + group.name;
    }

    /** @return true when saved (or nothing to save) */
    private boolean save() {
        if (current == null) return true;
        List<String> errors = editor.validate();
        if (!errors.isEmpty()) {
            Dialogs.message(stage, Alert.AlertType.WARNING,
                    currentIsGroup ? "Cannot save the group" : "Cannot save the profile", String.join("\n", errors));
            return false;
        }
        Profile edited = editor.read();
        if (currentIsGroup) store.putGroup(edited);
        else store.put(edited);
        if (!persist()) return false;
        current = edited;
        editor.load(edited, currentIsGroup);
        refreshTree();
        onEditorChange();
        terminals.forEach(TerminalTab::refreshCommandButtons);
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
        p.groupId = targetGroupId();
        p.name = uniqueName("New profile");
        store.put(p);
        persist();
        current = null;
        refreshTree();
        select(p.id);
        workspace.getSelectionModel().select(editorTab);
        editor.focusName();
    }

    private void newGroup() {
        if (!confirmLeave()) return;
        String parent = targetGroupId();
        Set<String> siblings = store.groups().stream().filter(g -> java.util.Objects.equals(g.groupId, parent))
                .map(g -> g.name.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        String name = "New group";
        for (int i = 2; siblings.contains(name.toLowerCase(Locale.ROOT)); i++) name = "New group " + i;
        Profile g = ProfileStore.newGroup(name, parent);
        store.putGroup(g);
        persist();
        current = null;
        refreshTree();
        select(g.id);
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
        select(copy.id);
        editor.focusName();
    }

    private void deleteSelected() {
        if (selectedGroup() != null) deleteGroup(selectedGroup());
        else deleteProfile();
    }

    private void deleteProfile() {
        Profile p = selectedProfile();
        if (p == null) return;
        List<String> users = store.jumpHostUsers(p.id);
        String extra = users.isEmpty() ? "" : "\n\nIt is the jump host of: " + String.join(", ", users)
                + ". Those will connect without it.";
        if (!Dialogs.confirm(stage, "Delete \"" + p.name + "\"?", "This cannot be undone." + extra)) return;
        try {
            launcher.deleteGeneratedSessions(store.resolve(p));
        } catch (RuntimeException e) {
            // registry not available
        }
        store.remove(p.id);
        afterDelete(p.groupId, "Deleted \"" + p.name + "\"");
    }

    private void deleteGroup(Profile g) {
        long profiles = store.all().stream().filter(p -> g.id.equals(p.groupId)).count();
        long groups = store.groups().stream().filter(o -> g.id.equals(o.groupId)).count();
        String parent = g.groupId == null ? "the top level" : "\"" + store.groupPath(g.groupId) + "\"";
        String content = profiles + groups == 0 ? "The group is empty."
                : "Its " + profiles + " profile(s) and " + groups + " sub-group(s) move to " + parent
                + ". They no longer inherit the settings of this group.";
        if (!Dialogs.confirm(stage, "Delete the group \"" + g.name + "\"?", content + "\nThis cannot be undone.")) return;
        store.removeGroup(g.id);
        afterDelete(g.groupId, "Deleted the group \"" + g.name + "\"");
    }

    private void afterDelete(String parentGroupId, String message) {
        persist();
        current = null;
        refreshTree();
        if (parentGroupId != null && store.isGroup(parentGroupId)) {
            select(parentGroupId);
        } else if (!store.all().isEmpty()) {
            select(store.all().get(0).id);
        } else {
            showEditor(false);
        }
        setStatus(message);
    }

    /**
     * Opens the profile with the options it inherits. @param mode TERMINAL, PUTTY, or null for the profile's /
     * application's default
     */
    private void open(Profile p, Profile.RunMode mode) {
        if (p == null || (current != null && current.id.equals(p.id) && currentIsGroup)) return;
        if (current != null && current.id.equals(p.id) && editor.isDirty()) {
            if (!save()) return;
            p = current;
        }
        Profile r = store.resolve(p);
        Profile.RunMode m = mode != null ? mode : r.runMode != Profile.RunMode.DEFAULT ? r.runMode
                : settings.defaultRunMode == Profile.RunMode.DEFAULT ? Profile.RunMode.TERMINAL : settings.defaultRunMode;
        if (m == Profile.RunMode.TERMINAL && !Connectors.supports(r.protocol)) {
            setStatus(r.protocol.label + " needs PuTTY: opening in PuTTY");
            m = Profile.RunMode.PUTTY;
        }
        if (m == Profile.RunMode.PUTTY && PuttyLocator.findPutty(settings.puttyPath).isEmpty()
                && Connectors.supports(r.protocol)) {
            setStatus("putty.exe not found: opening in a terminal tab");
            m = Profile.RunMode.TERMINAL;
        }
        p.lastUsed = System.currentTimeMillis();
        persist();
        if (m == Profile.RunMode.PUTTY) {
            try {
                launcher.launch(r);
                setStatus("Started PuTTY for \"" + r.name + "\"");
            } catch (Exception e) {
                Dialogs.error(stage, "Cannot start PuTTY for \"" + r.name + "\"", e);
            }
        } else {
            openTerminal(r);
        }
    }

    /** @param p the resolved profile; reconnections and the Commands menu look it up again by id */
    private void openTerminal(Profile p) {
        openTerminal(p, workspace.getTabs().size());
    }

    /** Opens a terminal tab at the given position in the tab bar. */
    private void openTerminal(Profile p, int index) {
        TerminalTab t = new TerminalTab(p, store::resolved,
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
        t.tab().setContextMenu(terminalTabMenu(t));
        workspace.getTabs().add(Math.min(index, workspace.getTabs().size()), t.tab());
        workspace.getSelectionModel().select(t.tab());
        t.connect();
    }

    /** Right-click menu of a connection tab. */
    private ContextMenu terminalTabMenu(TerminalTab t) {
        MenuItem duplicate = item("Duplicate connection", null, () -> duplicateConnection(t));
        MenuItem reconnect = item("Reconnect", null, t::connect);
        MenuItem disconnect = item("Disconnect", null, t::disconnect);
        MenuItem close = item("Close", null, () -> closeTerminal(t));
        MenuItem closeOthers = item("Close other connections", null, () ->
                new ArrayList<>(terminals).stream().filter(o -> o != t).forEach(this::closeTerminal));
        ContextMenu menu = new ContextMenu(duplicate, new SeparatorMenuItem(), reconnect, disconnect,
                new SeparatorMenuItem(), close, closeOthers);
        menu.setOnShowing(e -> {
            reconnect.setDisable(t.isConnected());
            disconnect.setDisable(!t.isConnected());
            closeOthers.setDisable(terminals.size() < 2);
        });
        return menu;
    }

    /** Opens a second connection with the same profile, in a new tab right after this one. */
    private void duplicateConnection(TerminalTab t) {
        Profile p = store.resolved(t.profileId());
        if (p == null) p = t.profile();
        openTerminal(p, workspace.getTabs().indexOf(t.tab()) + 1);
        setStatus("Opened a second connection to \"" + p.name + "\"");
    }

    /** Closes a connection tab, asking first when it is connected. */
    private void closeTerminal(TerminalTab t) {
        if (t.isConnected() && !Dialogs.confirm(stage, "Close \"" + t.tab().getText() + "\"?",
                "The connection will be closed.")) {
            return;
        }
        t.close();
        terminals.remove(t);
        workspace.getTabs().remove(t.tab());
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
            if (chosen.isEmpty()) return;
            Profile group = store.groups().stream().filter(g -> g.groupId == null && g.name.equalsIgnoreCase("Imported"))
                    .findFirst().orElseGet(() -> {
                        Profile g = ProfileStore.newGroup("Imported", null);
                        store.putGroup(g);
                        return g;
                    });
            String lastId = null;
            for (String name : chosen) {
                Profile p = SessionMapper.fromSession(name, sessions.read(name));
                p.name = uniqueName(name);
                p.groupId = group.id;
                store.put(p);
                lastId = p.id;
            }
            persist();
            refreshTree();
            if (lastId != null && confirmLeave()) select(lastId);
            setStatus("Imported " + chosen.size() + " PuTTY session(s) into the group \"" + group.name + "\"");
        });
    }

    private void exportProfile() {
        Profile p = selectedProfile();
        if (p == null) return;
        TextInputDialog d = new TextInputDialog(p.name);
        d.initOwner(stage);
        d.setTitle("Export as PuTTY saved session");
        d.setHeaderText("Write \"" + p.name + "\" (with the settings it inherits) as a PuTTY saved session.\n"
                + "The login password is not exported (PuTTY never stores it).");
        d.setContentText("Session name:");
        d.showAndWait().map(String::trim).filter(s -> !s.isEmpty()).ifPresent(name -> {
            if (sessions.exists(name) && !Dialogs.confirm(stage, "Replace the PuTTY session \"" + name + "\"?",
                    "A saved session with this name already exists.")) {
                return;
            }
            try {
                launcher.exportAsSession(store.resolve(p), name);
                setStatus("Exported to PuTTY session \"" + name + "\"");
                editor.setPuttySessions(sessionNames());
            } catch (RuntimeException e) {
                Dialogs.error(stage, "Cannot write the PuTTY session", e);
            }
        });
    }

    private void manageUsers() {
        UsersDialog.edit(stage, store.users(), store::usersOf).ifPresent(list -> {
            store.setUsers(list);
            if (!persist()) return;
            if (current != null && !editor.isDirty()) {
                loadEditor(current, currentIsGroup);
            } else {
                editor.refreshChoices();
            }
            refreshTree();
            setStatus("Saved " + list.size() + " user(s)");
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
            terminals.forEach(TerminalTab::refreshCommandButtons);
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
