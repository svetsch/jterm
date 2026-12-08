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
    /** Half the width of a split pane divider: a divider position is the middle of the divider. */
    private static final double DIVIDER_HALF_WIDTH = 3;

    private final Stage stage;
    private final ProfileStore store;
    private final AppSettings settings;
    private final SessionStore sessions;
    private final PuttyLauncher launcher;
    private final ProfileEditor editor;

    private final TreeView<Object> tree = new TreeView<>();
    private final TextField search = new TextField();
    private final Workspace workspace = new Workspace();
    private final Label status = new Label();
    /** Holds the selected connection's host statistics when they are shown in the status bar. */
    private final HBox statusStats = new HBox();
    private final List<TerminalTab> terminals = new ArrayList<>();

    /** Set while the editor dialog is open: refreshes its title and PuTTY command line preview. */
    private Runnable editorChanged = () -> {
    };
    private boolean editing;
    private boolean selecting;
    private final Set<String> collapsedGroups = new HashSet<>();
    private SplitPane split;
    private VBox profilePanel;
    /** The profile list and, under it, the file panel of the selected connection tab. */
    private final SplitPane leftSplit = new SplitPane();
    private final javafx.scene.layout.StackPane filesArea = new javafx.scene.layout.StackPane();
    private final Label noFiles = new Label("Select an SSH connection tab to browse its files.\nFiles can be "
            + "dragged in from Windows and out to it.");
    private final javafx.beans.property.BooleanProperty showFiles = new javafx.beans.property.SimpleBooleanProperty();
    private final javafx.scene.control.CheckMenuItem showFilesItem = new javafx.scene.control.CheckMenuItem("File panel");
    private final javafx.scene.control.CheckMenuItem showProfilesItem = new javafx.scene.control.CheckMenuItem("Profile list");
    private final javafx.beans.property.BooleanProperty showProfiles = new javafx.beans.property.SimpleBooleanProperty(true);
    /** The whole left column is folded away; a thin strip with a button brings it back. */
    private final javafx.beans.property.BooleanProperty sidebarCollapsed = new javafx.beans.property.SimpleBooleanProperty();
    private final javafx.scene.control.CheckMenuItem collapseItem = new javafx.scene.control.CheckMenuItem("Collapse side bar");
    private final VBox rail = new VBox();
    private final javafx.scene.control.ToggleGroup statsGroup = new javafx.scene.control.ToggleGroup();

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
        root.setTop(menuBar());

        // left: search + tree
        search.setPromptText("Search profiles (Ctrl+Shift+F)");
        search.textProperty().addListener((o, a, b) -> refreshTree());
        tree.setShowRoot(false);
        tree.setCellFactory(tv -> new ProfileTreeCell());
        tree.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2 && selectedProfile() != null) {
                open(selectedProfile(), null);
            }
        });
        tree.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER && selectedProfile() != null) open(selectedProfile(), null);
            if (e.getCode() == KeyCode.DELETE && tree.getSelectionModel().getSelectedItem() != null) deleteSelected();
            if (e.getCode() == KeyCode.F2) editSelected();
        });
        tree.setContextMenu(treeMenu());
        Button collapse = new Button("«");
        collapse.getStyleClass().add("sidebar-toggle");
        collapse.setFocusTraversable(false);
        collapse.setTooltip(new Tooltip("Collapse the side bar (Ctrl+Shift+L)"));
        collapse.setOnAction(e -> sidebarCollapsed.set(true));
        HBox searchRow = new HBox(4, search, collapse);
        HBox.setHgrow(search, Priority.ALWAYS);
        VBox left = new VBox(6, searchRow, tree);
        left.setPadding(new Insets(6));
        VBox.setVgrow(tree, Priority.ALWAYS);

        // right: the connection tabs only (profiles and groups are edited in a dialog), in one or more panes
        Label hint = new Label("No connection open.\n\nDouble-click a profile, or select it and press Enter, to "
                + "connect.\nF2 or right-click › Edit... changes a profile or a group.");
        hint.getStyleClass().add("help-text");
        hint.setWrapText(true);
        hint.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);
        hint.visibleProperty().bind(workspace.emptyProperty());
        workspace.node().visibleProperty().bind(workspace.emptyProperty().not());
        javafx.scene.layout.StackPane workspaceArea = new javafx.scene.layout.StackPane(hint, workspace.node());
        workspace.selectedTabProperty().addListener((o, a, b) -> {
            terminals.stream().filter(t -> t.tab() == b).findFirst().ifPresent(TerminalTab::focus);
            syncFilesPanel();
        });

        profilePanel = left;
        noFiles.getStyleClass().add("help-text");
        noFiles.setWrapText(true);
        noFiles.setStyle("-fx-padding: 12;");
        filesArea.getChildren().setAll(noFiles);
        filesArea.setMinHeight(120);
        leftSplit.setOrientation(javafx.geometry.Orientation.VERTICAL);
        split = new SplitPane(leftSplit, workspaceArea);
        split.setDividerPositions(settings.dividerPosition);
        SplitPane.setResizableWithParent(leftSplit, false);
        root.setCenter(split);
        showProfilesItem.selectedProperty().bindBidirectional(showProfiles);
        showFilesItem.selectedProperty().bindBidirectional(showFiles);
        showProfiles.set(settings.showProfiles);
        showFiles.set(settings.showFiles);
        collapseItem.selectedProperty().bindBidirectional(sidebarCollapsed);
        sidebarCollapsed.set(settings.sidebarCollapsed);
        Button expand = new Button("»");
        expand.getStyleClass().add("sidebar-toggle");
        expand.setFocusTraversable(false);
        expand.setTooltip(new Tooltip("Show the side bar: profiles and files (Ctrl+Shift+L)"));
        expand.setOnAction(e -> expandSidebar());
        rail.getChildren().setAll(expand);
        rail.getStyleClass().add("sidebar-rail");
        rail.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY) expandSidebar();
        });
        root.setLeft(rail);
        updateLeft();
        sidebarCollapsed.addListener((o, a, b) -> {
            settings.sidebarCollapsed = b;
            updateLeft();
            updateFilesArea();
            terminals.stream().filter(t -> t.tab() == workspace.selectedTab()).findFirst().ifPresent(TerminalTab::focus);
        });
        showProfiles.addListener((o, a, b) -> {
            settings.showProfiles = b;
            updateLeft();
        });
        showFiles.addListener((o, a, b) -> {
            settings.showFiles = b;
            updateLeft();
            updateFilesArea();
        });

        Region statusSpacer = new Region();
        HBox.setHgrow(statusSpacer, Priority.ALWAYS);
        statusStats.setAlignment(javafx.geometry.Pos.CENTER_RIGHT);
        HBox statusBar = new HBox(8, status, statusSpacer, statusStats);
        statusBar.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        statusBar.getStyleClass().add("status-bar");
        root.setBottom(statusBar);

        editor.onChange(() -> editorChanged.run());

        Scene scene = new Scene(root, settings.windowWidth, settings.windowHeight);
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.N, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN), this::newProfile);
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.G, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN), this::newGroup);
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.F, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN), () -> {
            showProfiles.set(true);
            sidebarCollapsed.set(false);
            search.requestFocus();
        });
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
                item("New profile...", "Ctrl+Shift+N", this::newProfile),
                item("New group...", "Ctrl+Shift+G", this::newGroup),
                item("Import PuTTY sessions...", null, this::importSessions),
                new SeparatorMenuItem(),
                item("Change master password...", null, this::changeMasterPassword),
                item("Settings...", null, this::editSettings),
                new SeparatorMenuItem(),
                item("Exit", null, () -> stage.fireEvent(new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST))));
        Menu profile = new Menu("_Profile");
        profile.getItems().addAll(profileActions());
        Menu view = new Menu("_View");
        showProfilesItem.setAccelerator(KeyCombination.keyCombination("Shortcut+Shift+B"));
        showFilesItem.setAccelerator(KeyCombination.keyCombination("Shortcut+Shift+E"));
        collapseItem.setAccelerator(KeyCombination.keyCombination("Shortcut+Shift+L"));
        Menu stats = new Menu("Host statistics (CPU, memory, disk, IO)");
        for (AppSettings.StatsPlacement where : AppSettings.StatsPlacement.values()) {
            javafx.scene.control.RadioMenuItem r = new javafx.scene.control.RadioMenuItem(where.label);
            r.setToggleGroup(statsGroup);
            r.setUserData(where);
            r.setOnAction(e -> {
                settings.statsPlacement = where;
                applyStats();
            });
            stats.getItems().add(r);
        }
        stats.setOnShowing(e -> statsGroup.getToggles().forEach(t -> t.setSelected(t.getUserData() == settings.statsPlacement)));
        MenuItem splitRight = item("Split right", null, () -> splitSelected(javafx.geometry.Orientation.HORIZONTAL));
        MenuItem splitDown = item("Split down", null, () -> splitSelected(javafx.geometry.Orientation.VERTICAL));
        MenuItem tile = item("Tile all connections", "Ctrl+Shift+T", workspace::tileAll);
        MenuItem merge = item("Merge all panes", "Ctrl+Shift+M", workspace::mergeAll);
        MenuItem nextPane = item("Next pane", "F6", this::focusNextPane);
        view.setOnShowing(e -> {
            Tab sel = workspace.selectedTab();
            boolean canSplit = sel != null && workspace.canSplit(sel);
            splitRight.setDisable(!canSplit);
            splitDown.setDisable(!canSplit);
        });
        view.getItems().addAll(collapseItem, showProfilesItem, showFilesItem, new SeparatorMenuItem(),
                splitRight, splitDown, tile, merge, nextPane, new SeparatorMenuItem(), stats);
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
        return new MenuBar(file, profile, view, tools, help);
    }

    /**
     * Actions on the profile or group selected in the list, for the Profile menu and the list's right-click menu.
     * Entries that need a profile (or any selection) are greyed out without one.
     */
    private List<MenuItem> profileActions() {
        MenuItem openTab = item("Open in terminal tab", null, () -> open(selectedProfile(), Profile.RunMode.TERMINAL));
        MenuItem openPutty = item("Open in PuTTY", null, () -> open(selectedProfile(), Profile.RunMode.PUTTY));
        MenuItem editItem = item("Edit...    (F2 in the list)", null, this::editSelected);
        MenuItem newProfileItem = item("New profile...", null, this::newProfile);
        MenuItem newGroupItem = item("New group...", null, this::newGroup);
        MenuItem duplicate = item("Duplicate...", null, this::duplicateProfile);
        MenuItem delete = item("Delete", null, this::deleteSelected);
        MenuItem export = item("Export as PuTTY saved session...", null, this::exportProfile);
        BooleanBinding noProfile = Bindings.createBooleanBinding(() -> selectedProfile() == null,
                tree.getSelectionModel().selectedItemProperty());
        for (MenuItem i : List.of(openTab, openPutty, duplicate, export)) i.disableProperty().bind(noProfile);
        for (MenuItem i : List.of(editItem, delete)) {
            i.disableProperty().bind(tree.getSelectionModel().selectedItemProperty().isNull());
        }
        return List.of(openTab, openPutty, new SeparatorMenuItem(), editItem, newProfileItem, newGroupItem, duplicate,
                delete, new SeparatorMenuItem(), export);
    }

    private ContextMenu treeMenu() {
        return new ContextMenu(profileActions().toArray(MenuItem[]::new));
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
        TreeItem<Object> sel = tree.getSelectionModel().getSelectedItem();
        String selectedId = sel == null ? null : idOf(sel.getValue());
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
        if (!canMove(id, targetGroupId)) return false;
        Profile p = store.find(id).orElse(null);
        boolean isGroup = p == null;
        if (isGroup) p = store.findGroup(id).orElse(null);
        if (p == null) return false;
        p.groupId = targetGroupId;
        if (isGroup) store.putGroup(p);
        persist();
        refreshTree();
        select(id);
        setStatus("Moved \"" + p.name + "\" to " + (targetGroupId == null ? "the top level" : store.groupPath(targetGroupId)));
        return true;
    }

    // ================================================================================================================
    // Editor

    private List<String> sessionNames() {
        try {
            return sessions.list().stream()
                    .filter(n -> !n.startsWith(settings.generatedSessionPrefix)).toList();
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    /**
     * Edits a profile or a group in a modal dialog.
     *
     * @return the edited copy when saved, empty when cancelled
     */
    private Optional<Profile> editInDialog(Profile p, boolean group, String header, boolean isNew) {
        editor.setPuttySessions(sessionNames());
        editor.load(p, group);

        TextArea preview = new TextArea();
        preview.setEditable(false);
        preview.setWrapText(true);
        preview.setPrefRowCount(3);
        preview.getStyleClass().add("preview");
        Label previewNote = new Label();
        previewNote.getStyleClass().add("help-text");
        previewNote.setWrapText(true);
        Label previewLabel = new Label("PuTTY command line");
        previewLabel.getStyleClass().add("section-header");
        VBox previewBox = new VBox(4, previewLabel, preview, previewNote);
        previewBox.setPadding(new Insets(6, 2, 0, 2));
        BorderPane content = new BorderPane(editor.node());
        if (!group) content.setBottom(previewBox);
        content.setPrefSize(settings.editorWidth, settings.editorHeight);

        javafx.scene.control.Dialog<ButtonType> d = new javafx.scene.control.Dialog<>();
        d.initOwner(stage);
        d.setHeaderText(header);
        ButtonType saveType = new ButtonType("Save", javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        d.getDialogPane().getButtonTypes().addAll(saveType, ButtonType.CANCEL);
        d.getDialogPane().setContent(content);
        d.setResizable(true);

        Runnable update = () -> {
            Profile edited = editor.read();
            d.setTitle((group ? "Group: " : "Profile: ") + edited.name + (editor.isDirty() ? " *" : ""));
            if (group) return;
            try {
                Profile r = store.resolve(edited);
                preview.setText(CommandBuilder.toDisplayString(launcher.preview(r, r.password)));
                List<String> generated = launcher.generatedSessionsFor(r);
                previewNote.setText(generated.isEmpty() ? ""
                        : "PuTTY mode also writes the saved session(s) " + String.join(", ", generated)
                        + " (settings PuTTY only reads from saved sessions). The password is passed through a "
                        + "temporary file, never on the command line.");
            } catch (RuntimeException e) {
                preview.setText("(" + e.getMessage() + ")");
            }
        };
        update.run();

        javafx.scene.Node save = d.getDialogPane().lookupButton(saveType);
        save.addEventFilter(javafx.event.ActionEvent.ACTION, e -> {
            List<String> errors = editor.validate();
            if (!errors.isEmpty()) {
                Dialogs.message(d.getDialogPane().getScene().getWindow(), Alert.AlertType.WARNING,
                        group ? "Cannot save the group" : "Cannot save the profile", String.join("\n", errors));
                e.consume();
            }
        });
        // Cancel, Escape or the window's X: ask before throwing changes away
        d.setOnCloseRequest(e -> {
            if (d.getResult() != saveType && editor.isDirty() && !Dialogs.confirm(
                    d.getDialogPane().getScene().getWindow(), "Discard the changes?",
                    "The changes made to \"" + editor.read().name + "\" are lost.")) {
                d.setResult(null);
                e.consume();
            }
        });
        if (isNew) Platform.runLater(editor::focusName);

        editorChanged = update;
        editing = true;
        try {
            Optional<ButtonType> r = d.showAndWait();
            settings.editorWidth = content.getWidth();
            settings.editorHeight = content.getHeight();
            return r.filter(b -> b == saveType).map(b -> editor.read());
        } finally {
            editorChanged = () -> {
            };
            editing = false;
        }
    }

    /** Edits the selected profile or group (F2, Edit, double-click on a group's settings). */
    private void editSelected() {
        Profile g = selectedGroup();
        Profile p = selectedProfile();
        if (g != null) editGroup(g, "Group \"" + store.groupPath(g.id) + "\"", false);
        else if (p != null) editProfile(p, "Profile \"" + p.name + "\"", false);
    }

    private void editProfile(Profile p, String header, boolean isNew) {
        editInDialog(p, false, header, isNew).ifPresent(edited -> {
            store.put(edited);
            if (!persist()) return;
            refreshTree();
            select(edited.id);
            terminals.forEach(TerminalTab::refreshCommandButtons);
            setStatus("Saved \"" + edited.name + "\"");
        });
    }

    private void editGroup(Profile g, String header, boolean isNew) {
        editInDialog(g, true, header, isNew).ifPresent(edited -> {
            store.putGroup(edited);
            if (!persist()) return;
            refreshTree();
            select(edited.id);
            terminals.forEach(TerminalTab::refreshCommandButtons);
            setStatus("Saved the group \"" + edited.name + "\"");
        });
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
        Profile p = new Profile();
        p.groupId = targetGroupId();
        p.name = uniqueName("New profile");
        String where = p.groupId == null ? "" : " in \"" + store.groupPath(p.groupId) + "\"";
        editProfile(p, "New profile" + where, true);
    }

    private void newGroup() {
        String parent = targetGroupId();
        Set<String> siblings = store.groups().stream().filter(g -> java.util.Objects.equals(g.groupId, parent))
                .map(g -> g.name.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        String name = "New group";
        for (int i = 2; siblings.contains(name.toLowerCase(Locale.ROOT)); i++) name = "New group " + i;
        String where = parent == null ? "" : " in \"" + store.groupPath(parent) + "\"";
        editGroup(ProfileStore.newGroup(name, parent), "New group" + where, true);
    }

    private void duplicateProfile() {
        Profile src = selectedProfile();
        if (src == null) return;
        Profile copy = Json.copy(src, Profile.class);
        copy.id = java.util.UUID.randomUUID().toString();
        copy.name = uniqueName(src.name + " (copy)");
        copy.lastUsed = 0;
        copy.commands.forEach(c -> c.id = java.util.UUID.randomUUID().toString());
        editProfile(copy, "Copy of \"" + src.name + "\"", true);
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
        refreshTree();
        if (parentGroupId != null && store.isGroup(parentGroupId)) {
            select(parentGroupId);
        } else if (!store.all().isEmpty()) {
            select(store.all().get(0).id);
        }
        setStatus(message);
    }

    /**
     * Opens the profile with the options it inherits. @param mode TERMINAL, PUTTY, or null for the profile's /
     * application's default
     */
    private void open(Profile p, Profile.RunMode mode) {
        if (p == null) return;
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
        openTerminal(p, null);
    }

    /** Opens a terminal tab in the active pane, or right after the given tab in its pane. */
    private void openTerminal(Profile p, Tab after) {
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
        // an SSH connection opens the file panel on its files
        // the file panel follows the selected tab: open on a live SSH connection, closed otherwise
        t.onFilesAvailable(this::syncFilesPanel);
        t.onFilesGone(() -> Platform.runLater(this::syncFilesPanel));
        if (after == null) workspace.add(t.tab());
        else workspace.addAfter(t.tab(), after);
        t.connect();
    }

    /** Right-click menu of a connection tab. */
    private ContextMenu terminalTabMenu(TerminalTab t) {
        Menu commands = new Menu("Commands");
        MenuItem duplicate = item("Duplicate connection", null, () -> duplicateConnection(t));
        // connect() closes the current connection first: on a live tab this restarts it
        MenuItem reconnect = item("Reconnect", null, () -> {
            boolean restart = t.isConnected();
            t.connect();
            if (restart) setStatus("Restarted the connection to \"" + t.tab().getText() + "\"");
        });
        MenuItem disconnect = item("Disconnect", null, t::disconnect);
        MenuItem close = item("Close", null, () -> closeTerminal(t));
        MenuItem closeOthers = item("Close other connections", null, () ->
                new ArrayList<>(terminals).stream().filter(o -> o != t).forEach(this::closeTerminal));
        MenuItem splitRight = item("Split right", null, () -> workspace.split(t.tab(), javafx.geometry.Orientation.HORIZONTAL));
        MenuItem splitDown = item("Split down", null, () -> workspace.split(t.tab(), javafx.geometry.Orientation.VERTICAL));
        MenuItem moveNext = item("Move to next pane", null, () -> workspace.moveToNextPane(t.tab()));
        MenuItem tile = item("Tile all connections", null, workspace::tileAll);
        MenuItem merge = item("Merge all panes", null, workspace::mergeAll);
        Menu view = new Menu("Split view", null, splitRight, splitDown, moveNext, new SeparatorMenuItem(), tile, merge);
        ContextMenu menu = new ContextMenu(commands, new SeparatorMenuItem(), duplicate, view, new SeparatorMenuItem(),
                reconnect, disconnect,
                new SeparatorMenuItem(), close, closeOthers);
        menu.setOnShowing(e -> {
            commands.getItems().setAll(t.commandMenuItems());
            commands.setDisable(!t.isConnected());
            reconnect.setText(t.isConnected() ? "Restart connection" : "Reconnect");
            disconnect.setDisable(!t.isConnected());
            closeOthers.setDisable(terminals.size() < 2);
            splitRight.setDisable(!workspace.canSplit(t.tab()));
            splitDown.setDisable(!workspace.canSplit(t.tab()));
            moveNext.setDisable(workspace.paneCount() < 2);
            tile.setDisable(terminals.size() < 2);
            merge.setDisable(workspace.paneCount() < 2);
        });
        return menu;
    }

    /** Opens a second connection with the same profile, in a new tab right after this one. */
    private void duplicateConnection(TerminalTab t) {
        Profile p = store.resolved(t.profileId());
        if (p == null) p = t.profile();
        openTerminal(p, t.tab());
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
        workspace.remove(t.tab());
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
            if (lastId != null) select(lastId);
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
            if (editing) editor.refreshChoices();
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
        d.setHeaderText("Commands available in every terminal tab (right-click the tab > Commands).\n"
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
            applyStats();
            UiTheme.refresh();
            editor.refreshAppearance();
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
        long open = terminals.stream().filter(TerminalTab::isConnected).count();
        if (open > 0 && !Dialogs.confirm(stage, "Exit jterm?", open + " terminal connection(s) will be closed.")) {
            e.consume();
            return;
        }
        new ArrayList<>(terminals).forEach(TerminalTab::close);
        saveSettings();
    }

    /**
     * Lays out the left column: the profile list and/or the file panel under it. With both hidden, the editor
     * and the terminals take the whole width.
     */
    private void updateLeft() {
        List<javafx.scene.Node> items = new ArrayList<>();
        if (!sidebarCollapsed.get()) {
            if (showProfiles.get()) items.add(profilePanel);
            if (showFiles.get()) items.add(filesArea);
        }
        // the strip with the expand button replaces the column while it is folded away
        rail.setVisible(items.isEmpty());
        rail.setManaged(items.isEmpty());
        boolean inSplit = split.getItems().contains(leftSplit);
        if (items.isEmpty()) {
            if (inSplit) {
                rememberSidebarWidth();
                split.getItems().remove(leftSplit);
            }
            return;
        }
        if (!leftSplit.getItems().equals(items)) leftSplit.getItems().setAll(items);
        if (items.size() == 2) {
            leftSplit.setDividerPositions(settings.filesDividerPosition);
            leftSplit.getDividers().get(0).positionProperty().addListener((o, a, b) -> {
                if (leftSplit.getItems().size() == 2) settings.filesDividerPosition = b.doubleValue();
            });
        }
        if (!inSplit) {
            split.getItems().add(0, leftSplit);
            restoreSidebarWidth();
        }
    }

    /** Notes the left column's width (pixels, and share of the window) before it is folded away or jterm closes. */
    private void rememberSidebarWidth() {
        if (!split.getItems().contains(leftSplit) || split.getDividers().isEmpty()) return;
        settings.dividerPosition = split.getDividerPositions()[0];
        if (leftSplit.getWidth() > 0) settings.sidebarWidth = leftSplit.getWidth();
    }

    /**
     * Gives the re-added left column the width it had, in pixels, even when the window was resized meanwhile. The
     * window is laid out first: a split pane lays a re-added item out at its minimum width, replacing a position
     * set before that layout (it then came back a few pixels wide).
     */
    private void restoreSidebarWidth() {
        javafx.scene.Parent root = split.getScene() == null ? null : split.getScene().getRoot();
        if (root == null) {
            split.setDividerPositions(settings.dividerPosition);
            return;
        }
        root.applyCss();
        root.layout();
        double total = split.getWidth();
        double position = settings.sidebarWidth > 0 && total > 0
                ? (settings.sidebarWidth + DIVIDER_HALF_WIDTH) / total : settings.dividerPosition;
        split.setDividerPositions(Math.max(0.05, Math.min(0.85, position)));
        root.layout();
    }

    /**
     * The file panel follows the selected tab: it shows that connection's files when it is a live SSH connection,
     * and closes for other tabs, after a disconnection or when the tab is closed.
     */
    private void syncFilesPanel() {
        Tab selected = workspace.selectedTab();
        boolean live = terminals.stream().anyMatch(t -> t.tab() == selected && t.hasFiles());
        showFiles.set(live);
        updateFilesArea();
        updateStatusStats();
    }

    /** Shows the selected connection's host statistics in the status bar, when they are placed there. */
    private void updateStatusStats() {
        javafx.scene.Node shown = null;
        if (settings.statsPlacement == AppSettings.StatsPlacement.STATUS_BAR) {
            Tab selected = workspace.selectedTab();
            shown = terminals.stream().filter(t -> t.tab() == selected).findFirst()
                    .map(TerminalTab::statsNode).orElse(null);
        }
        if (shown == null) statusStats.getChildren().clear();
        else if (statusStats.getChildren().size() != 1 || statusStats.getChildren().get(0) != shown) {
            statusStats.getChildren().setAll(shown);
        }
    }

    /** After a change of the statistics placement or interval: starts or stops the pollers and moves the widgets. */
    private void applyStats() {
        statusStats.getChildren().clear();
        terminals.forEach(TerminalTab::applyStatsPlacement);
        updateStatusStats();
        if (settings.statsPlacement != AppSettings.StatsPlacement.OFF && terminals.stream().noneMatch(TerminalTab::hasFiles)) {
            setStatus("Host statistics appear in SSH connections to Linux hosts.");
        }
    }

    private void expandSidebar() {
        sidebarCollapsed.set(false);
        if (!showProfiles.get() && !showFiles.get()) showProfiles.set(true);
    }

    /** Moves the selected connection to a new pane to the right or below. */
    private void splitSelected(javafx.geometry.Orientation orientation) {
        Tab sel = workspace.selectedTab();
        if (sel != null) workspace.split(sel, orientation);
    }

    private void focusNextPane() {
        workspace.focusNextPane();
        terminals.stream().filter(t -> t.tab() == workspace.selectedTab()).findFirst().ifPresent(TerminalTab::focus);
    }

    /** Shows the files of the selected connection tab; each tab keeps its own folder and transfers. */
    private void updateFilesArea() {
        Tab selected = workspace.selectedTab();
        TerminalTab current = terminals.stream().filter(t -> t.tab() == selected).findFirst().orElse(null);
        boolean visible = showFiles.get() && !sidebarCollapsed.get();
        for (TerminalTab t : terminals) t.files().setShown(visible && t == current);
        javafx.scene.Node shown = current == null ? noFiles : current.files().node();
        if (filesArea.getChildren().size() != 1 || filesArea.getChildren().get(0) != shown) {
            filesArea.getChildren().setAll(shown);
        }
    }

    private void saveSettings() {
        settings.windowWidth = stage.getWidth();
        settings.windowHeight = stage.getHeight();
        if (split != null) rememberSidebarWidth();
        try {
            settings.save(AppPaths.settingsFile());
        } catch (IOException ex) {
            System.err.println("Cannot save settings: " + ex.getMessage());
        }
    }
}
