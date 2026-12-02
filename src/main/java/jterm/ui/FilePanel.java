package jterm.ui;

import com.jcraft.jsch.Session;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.ToolBar;
import javafx.scene.control.Tooltip;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.DragEvent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import jterm.files.RemoteFile;
import jterm.files.RemoteFileSystem;
import jterm.files.RemoteFileSystems;
import jterm.files.TransferProgress;
import jterm.store.AppPaths;

import java.awt.Desktop;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The remote files of an SSH terminal tab (SFTP, or scp when the server has no SFTP). Files dropped from Windows
 * are uploaded; files dragged out are downloaded first, then dropped where they are released.
 */
public final class FilePanel {

    /** Dragging bigger selections out would freeze the window while they download: use Download instead. */
    private static final long MAX_DRAG_OUT_BYTES = 200L * 1024 * 1024;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
            .withZone(ZoneId.systemDefault());

    private final java.util.function.Supplier<Window> owner;
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "jterm-files");
        t.setDaemon(true);
        return t;
    });
    private final ObservableList<RemoteFile> items = FXCollections.observableArrayList();
    private final TableView<RemoteFile> table = new TableView<>(items);
    private final TextField path = new TextField();
    private final Label status = new Label();
    private final ProgressBar bar = new ProgressBar();
    private final Button cancel = new Button("Cancel");
    private final HBox progressBox;
    private final Label placeholder = new Label("Not connected");
    private final Label title = new Label("Files");
    private String unavailable;
    private final List<Button> toolButtons = new ArrayList<>();
    private final VBox root;

    private Session session;
    private RemoteFileSystem fs;
    private String cwd;
    private boolean shown;
    private boolean busy;
    private boolean draggingOut;
    private volatile boolean cancelRequested;

    FilePanel(java.util.function.Supplier<Window> owner) {
        this.owner = owner;

        TableColumn<RemoteFile, RemoteFile> name = new TableColumn<>("Name");
        name.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue()));
        name.setCellFactory(c -> new TableCell<>() {
            @Override
            protected void updateItem(RemoteFile f, boolean empty) {
                super.updateItem(f, empty);
                setText(empty || f == null ? null : (f.directory() ? "📁 " : "    ") + f.name() + (f.link() ? "  ↗" : ""));
            }
        });
        name.setComparator(Comparator.comparing((RemoteFile f) -> !f.directory())
                .thenComparing(f -> f.name().toLowerCase(Locale.ROOT)));
        name.setPrefWidth(220);
        TableColumn<RemoteFile, Long> size = new TableColumn<>("Size");
        size.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().size()));
        size.setCellFactory(c -> new TableCell<>() {
            @Override
            protected void updateItem(Long s, boolean empty) {
                super.updateItem(s, empty);
                setText(empty || s == null || s < 0 ? null : human(s));
            }
        });
        size.setStyle("-fx-alignment: CENTER-RIGHT;");
        size.setPrefWidth(75);
        TableColumn<RemoteFile, String> modified = new TableColumn<>("Modified");
        modified.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(
                c.getValue().modified() == null ? "" : DATE.format(c.getValue().modified())));
        modified.setPrefWidth(125);
        TableColumn<RemoteFile, String> perms = new TableColumn<>("Permissions");
        perms.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().permissions()));
        perms.setPrefWidth(95);
        table.getColumns().addAll(List.of(name, size, modified, perms));
        table.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        table.setPlaceholder(placeholder);
        table.setRowFactory(t -> folderDropRow());
        table.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2) openSelected();
        });
        table.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) openSelected();
            if (e.getCode() == KeyCode.BACK_SPACE) up();
            if (e.getCode() == KeyCode.DELETE) deleteSelected();
            if (e.getCode() == KeyCode.F5) refresh();
            if (e.getCode() == KeyCode.F2) renameSelected();
        });
        table.setContextMenu(contextMenu());
        installDragAndDrop();

        Button upB = tool("↑", "Parent folder (Backspace)", this::up);
        Button homeB = tool("⌂", "Home folder", this::home);
        Button refreshB = tool("⟳", "Refresh (F5)", this::refresh);
        Button uploadB = tool("Upload...", "Upload files into this folder (or drop them here)", this::uploadChosen);
        Button downloadB = tool("Download...", "Download the selection to a folder (or drag it out)", this::downloadSelected);
        path.setPromptText("remote folder");
        path.setOnAction(e -> cd(path.getText().strip()));
        HBox.setHgrow(path, Priority.ALWAYS);
        toolButtons.addAll(List.of(upB, homeB, refreshB, uploadB, downloadB));
        ToolBar bar1 = new ToolBar(upB, homeB, refreshB, path);
        ToolBar bar2 = new ToolBar(uploadB, downloadB);
        bar1.getStyleClass().add("files-toolbar");
        bar2.getStyleClass().add("files-toolbar");

        bar.setPrefWidth(120);
        cancel.setOnAction(e -> cancelRequested = true);
        progressBox = new HBox(6, bar, cancel);
        progressBox.setVisible(false);
        progressBox.managedProperty().bind(progressBox.visibleProperty());
        status.getStyleClass().add("help-text");
        status.setWrapText(true);
        HBox statusBox = new HBox(6, progressBox, status);
        statusBox.setStyle("-fx-padding: 4 6 4 6;");
        HBox.setHgrow(status, Priority.ALWAYS);
        title.getStyleClass().add("section-header");
        title.setStyle("-fx-padding: 4 6 2 6;");
        root = new VBox(title, bar1, bar2, table, statusBox);
        VBox.setVgrow(table, Priority.ALWAYS);
        root.getStyleClass().add("file-panel");
        root.setMinHeight(120);
        updateEnablement();
    }

    Node node() {
        return root;
    }

    /** The tab connected (session) or disconnected (null). */
    void setSession(Session s) {
        if (s == session) return;
        closeFileSystem();
        session = s;
        items.clear();
        cwd = null;
        path.clear();
        placeholder.setText(s != null ? "Loading..." : unavailable != null ? unavailable : "Not connected");
        status.setText("");
        if (s != null && shown) openFileSystem();
        updateEnablement();
    }

    /** The connection the panel belongs to, shown in its header. */
    void setTitle(String connection) {
        title.setText("Files of " + connection);
    }

    /** Why this connection has no files (not SSH), or null. */
    void setUnavailable(String reason) {
        unavailable = reason;
        if (session == null) placeholder.setText(reason != null ? reason : "Not connected");
    }

    /** The panel became visible (or hidden): files are only opened when first shown. */
    void setShown(boolean visible) {
        shown = visible;
        if (visible && session != null && fs == null && !busy) openFileSystem();
    }

    void close() {
        closeFileSystem();
        io.shutdownNow();
    }

    // ================================================================================================================
    // Navigation

    private void openFileSystem() {
        Session s = session;
        run("Opening the remote files...", () -> {
            RemoteFileSystem opened = RemoteFileSystems.open(s);
            String home = opened.home();
            return new Object[]{opened, home, opened.list(home)};
        }, r -> {
            if (session != s) {
                ((RemoteFileSystem) r[0]).close();
                return;
            }
            fs = (RemoteFileSystem) r[0];
            @SuppressWarnings("unchecked") List<RemoteFile> list = (List<RemoteFile>) r[2];
            show((String) r[1], list);
            status.setText("Connected with " + fs.kind() + ". Drop files here to upload them.");
        });
    }

    private void cd(String folder) {
        if (fs == null || folder == null || folder.isBlank()) return;
        String target = folder.startsWith("/") || cwd == null ? folder : RemoteFileSystem.join(cwd, folder);
        RemoteFileSystem f = fs;
        run("Listing " + target + "...", () -> f.list(target), list -> {
            show(target, list);
            status.setText(list.size() + " item(s)");
        });
    }

    private void show(String folder, List<RemoteFile> list) {
        cwd = folder;
        path.setText(folder);
        items.setAll(list);
        placeholder.setText("Empty folder: drop files here to upload them");
        table.scrollTo(0);
        updateEnablement();
    }

    private void up() {
        if (cwd != null) cd(RemoteFileSystem.parent(cwd));
    }

    private void home() {
        RemoteFileSystem f = fs;
        if (f == null) return;
        run("Opening the home folder...", f::home, this::cd);
    }

    private void refresh() {
        if (cwd != null) cd(cwd);
    }

    private void openSelected() {
        RemoteFile f = table.getSelectionModel().getSelectedItem();
        if (f == null) return;
        if (f.directory()) {
            cd(f.path());
            return;
        }
        // view locally: download to a temporary folder and open with the Windows default program
        Path folder = transferFolder();
        transfer("Downloading " + f.name(), progress -> {
            fs.download(f.path(), folder, progress);
            return folder.resolve(f.name());
        }, local -> {
            try {
                Desktop.getDesktop().open(local.toFile());
                status.setText("Opened a local copy of " + f.name() + " (changes are not uploaded)");
            } catch (IOException | UnsupportedOperationException e) {
                status.setText("Downloaded to " + local + " (no program to open it)");
            }
        });
    }

    // ================================================================================================================
    // File operations

    private void uploadChosen() {
        if (fs == null || cwd == null) return;
        FileChooser fc = new FileChooser();
        fc.setTitle("Upload to " + cwd);
        List<File> files = fc.showOpenMultipleDialog(owner.get());
        if (files != null) upload(files.stream().map(File::toPath).toList(), cwd);
    }

    private void upload(List<Path> files, String folder) {
        if (fs == null || files.isEmpty()) return;
        if (folder.equals(cwd)) {
            Set<String> existing = items.stream().map(RemoteFile::name).collect(Collectors.toSet());
            List<String> clash = files.stream().map(p -> p.getFileName().toString()).filter(existing::contains).toList();
            if (!clash.isEmpty() && !Dialogs.confirm(owner.get(), "Replace " + clash.size() + " item(s) in " + folder + "?",
                    String.join(", ", clash.stream().limit(8).toList()) + (clash.size() > 8 ? ", ..." : "")
                            + "\nFiles with the same name are overwritten; folders are merged.")) {
                return;
            }
        }
        RemoteFileSystem f = fs;
        transfer("Uploading " + describe(files.stream().map(p -> p.getFileName().toString()).toList()), progress -> {
            for (Path p : files) f.upload(p, folder, progress);
            return files.size();
        }, n -> {
            status.setText("Uploaded " + n + " item(s) to " + folder);
            refresh();
        });
    }

    private void downloadSelected() {
        List<RemoteFile> selected = List.copyOf(table.getSelectionModel().getSelectedItems());
        if (fs == null || selected.isEmpty()) return;
        DirectoryChooser dc = new DirectoryChooser();
        dc.setTitle("Download " + describe(selected.stream().map(RemoteFile::name).toList()) + " to");
        File dir = dc.showDialog(owner.get());
        if (dir == null) return;
        List<String> clash = selected.stream().map(RemoteFile::name).filter(n -> new File(dir, n).exists()).toList();
        if (!clash.isEmpty() && !Dialogs.confirm(owner.get(), "Replace " + clash.size() + " item(s) in " + dir + "?",
                String.join(", ", clash.stream().limit(8).toList()))) {
            return;
        }
        RemoteFileSystem f = fs;
        transfer("Downloading " + describe(selected.stream().map(RemoteFile::name).toList()), progress -> {
            for (RemoteFile r : selected) f.download(r.path(), dir.toPath(), progress);
            return selected.size();
        }, n -> status.setText("Downloaded " + n + " item(s) to " + dir));
    }

    private void newFolder() {
        if (fs == null || cwd == null) return;
        TextInputDialog d = new TextInputDialog("new folder");
        d.initOwner(owner.get());
        d.setTitle("New folder");
        d.setHeaderText("New folder in " + cwd);
        d.showAndWait().map(String::strip).filter(n -> !n.isEmpty() && !n.contains("/")).ifPresent(n -> {
            RemoteFileSystem f = fs;
            String target = RemoteFileSystem.join(cwd, n);
            run("Creating " + n + "...", () -> {
                f.mkdir(target);
                return target;
            }, t -> refresh());
        });
    }

    private void renameSelected() {
        RemoteFile r = table.getSelectionModel().getSelectedItem();
        if (fs == null || r == null) return;
        TextInputDialog d = new TextInputDialog(r.name());
        d.initOwner(owner.get());
        d.setTitle("Rename");
        d.setHeaderText("Rename " + r.path());
        d.showAndWait().map(String::strip).filter(n -> !n.isEmpty() && !n.contains("/") && !n.equals(r.name()))
                .ifPresent(n -> {
                    RemoteFileSystem f = fs;
                    String target = RemoteFileSystem.join(RemoteFileSystem.parent(r.path()), n);
                    run("Renaming " + r.name() + "...", () -> {
                        f.rename(r.path(), target);
                        return target;
                    }, t -> refresh());
                });
    }

    private void deleteSelected() {
        List<RemoteFile> selected = List.copyOf(table.getSelectionModel().getSelectedItems());
        if (fs == null || selected.isEmpty()) return;
        boolean folders = selected.stream().anyMatch(r -> r.directory() && !r.link());
        if (!Dialogs.confirm(owner.get(), "Delete " + describe(selected.stream().map(RemoteFile::name).toList()) + "?",
                (folders ? "Folders are deleted with everything in them. " : "") + "This cannot be undone.")) {
            return;
        }
        RemoteFileSystem f = fs;
        run("Deleting...", () -> {
            for (RemoteFile r : selected) f.delete(r);
            return selected.size();
        }, n -> {
            status.setText("Deleted " + n + " item(s)");
            refresh();
        });
    }

    private void copyPath() {
        RemoteFile r = table.getSelectionModel().getSelectedItem();
        ClipboardContent c = new ClipboardContent();
        c.putString(r != null ? r.path() : cwd == null ? "" : cwd);
        javafx.scene.input.Clipboard.getSystemClipboard().setContent(c);
    }

    private ContextMenu contextMenu() {
        MenuItem open = item("Open", this::openSelected);
        MenuItem download = item("Download to...", this::downloadSelected);
        MenuItem rename = item("Rename...", this::renameSelected);
        MenuItem delete = item("Delete", this::deleteSelected);
        MenuItem copy = item("Copy path", this::copyPath);
        MenuItem mkdir = item("New folder...", this::newFolder);
        MenuItem upload = item("Upload files...", this::uploadChosen);
        MenuItem refresh = item("Refresh", this::refresh);
        ContextMenu menu = new ContextMenu(open, download, rename, delete, copy, new SeparatorMenuItem(), mkdir, upload,
                refresh);
        menu.setOnShowing(e -> {
            boolean none = table.getSelectionModel().getSelectedItems().isEmpty();
            boolean off = fs == null || busy;
            for (MenuItem i : List.of(open, download, rename, delete)) i.setDisable(none || off);
            for (MenuItem i : List.of(mkdir, upload, refresh)) i.setDisable(off);
            rename.setDisable(rename.isDisable() || table.getSelectionModel().getSelectedItems().size() != 1);
        });
        return menu;
    }

    // ================================================================================================================
    // Drag and drop

    private void installDragAndDrop() {
        // in: files from Windows Explorer (or another tab's panel) are uploaded to the current folder
        table.setOnDragOver(e -> {
            if (canDrop(e)) e.acceptTransferModes(TransferMode.COPY);
            e.consume();
        });
        table.setOnDragDropped(e -> {
            boolean ok = canDrop(e);
            if (ok) {
                List<Path> files = e.getDragboard().getFiles().stream().map(File::toPath).toList();
                Platform.runLater(() -> upload(files, cwd));
            }
            e.setDropCompleted(ok);
            e.consume();
        });
        // out: the selection is downloaded to a temporary folder, then handed to Windows as files
        table.setOnDragDetected(e -> {
            List<RemoteFile> selected = List.copyOf(table.getSelectionModel().getSelectedItems());
            if (fs == null || busy || selected.isEmpty()) return;
            long known = selected.stream().filter(r -> !r.directory()).mapToLong(r -> Math.max(0, r.size())).sum();
            if (known > MAX_DRAG_OUT_BYTES) {
                status.setText("Too big to drag (" + human(known) + "): use Download instead.");
                return;
            }
            List<File> local = downloadForDrag(selected);
            if (local == null) return;
            Dragboard db = table.startDragAndDrop(TransferMode.COPY);
            ClipboardContent c = new ClipboardContent();
            c.putFiles(local);
            db.setContent(c);
            draggingOut = true;
            e.consume();
        });
        table.setOnDragDone(e -> {
            draggingOut = false;
            e.consume();
        });
    }

    /** A row of a folder takes drops into that folder. */
    private TableRow<RemoteFile> folderDropRow() {
        TableRow<RemoteFile> row = new TableRow<>();
        row.setOnDragOver(e -> {
            RemoteFile f = row.getItem();
            if (f != null && f.directory() && canDrop(e)) {
                e.acceptTransferModes(TransferMode.COPY);
                e.consume();
            }
        });
        row.setOnDragDropped(e -> {
            RemoteFile f = row.getItem();
            if (f != null && f.directory() && canDrop(e)) {
                List<Path> files = e.getDragboard().getFiles().stream().map(File::toPath).toList();
                Platform.runLater(() -> upload(files, f.path()));
                e.setDropCompleted(true);
                e.consume();
            }
        });
        return row;
    }

    private boolean canDrop(DragEvent e) {
        return fs != null && cwd != null && !busy && !draggingOut && e.getDragboard().hasFiles();
    }

    /** Downloads the selection before a drag starts (the window waits): Windows needs real files to drop. */
    private List<File> downloadForDrag(List<RemoteFile> selected) {
        Path folder = transferFolder();
        RemoteFileSystem f = fs;
        root.getScene().setCursor(Cursor.WAIT);
        status.setText("Downloading for the drag...");
        try {
            io.submit(() -> {
                for (RemoteFile r : selected) f.download(r.path(), folder, TransferProgress.NONE);
                return null;
            }).get(10, TimeUnit.MINUTES);
            status.setText("Drop " + describe(selected.stream().map(RemoteFile::name).toList())
                    + " in a Windows folder to copy it there");
            return selected.stream().map(r -> folder.resolve(r.name()).toFile()).toList();
        } catch (Exception ex) {
            Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
            status.setText("Cannot download for the drag: " + cause.getMessage());
            return null;
        } finally {
            root.getScene().setCursor(Cursor.DEFAULT);
        }
    }

    // ================================================================================================================
    // Background work

    private interface IoTask<T> {
        T call() throws Exception;
    }

    private interface TransferTask<T> {
        T call(TransferProgress progress) throws Exception;
    }

    /** Runs a remote operation on the panel's thread; failures show in the status line. */
    private <T> void run(String what, IoTask<T> task, java.util.function.Consumer<T> done) {
        if (busy) return;
        setBusy(true, what);
        io.submit(() -> {
            try {
                T result = task.call();
                Platform.runLater(() -> {
                    setBusy(false, "");
                    done.accept(result);
                });
            } catch (Exception e) {
                Platform.runLater(() -> {
                    setBusy(false, "");
                    if (items.isEmpty()) placeholder.setText("Cannot open the remote files");
                    status.setText(message(e));
                });
            }
        });
    }

    /** Like {@link #run} with a progress bar and a Cancel button; errors also open a dialog. */
    private <T> void transfer(String what, TransferTask<T> task, java.util.function.Consumer<T> done) {
        if (busy) return;
        cancelRequested = false;
        setBusy(true, what + "...");
        progressBox.setVisible(true);
        bar.setProgress(ProgressBar.INDETERMINATE_PROGRESS);
        AtomicLong lastUpdate = new AtomicLong();
        TransferProgress progress = new TransferProgress() {
            private long size;
            private long done;
            private String name;

            @Override
            public void file(String n, long s) {
                name = n;
                size = s;
                done = 0;
                Platform.runLater(() -> status.setText(what + ": " + n));
            }

            @Override
            public boolean bytes(long count) {
                done += count;
                long now = System.nanoTime();
                if (now - lastUpdate.get() > 100_000_000L) {
                    lastUpdate.set(now);
                    double p = size > 0 ? Math.min(1, (double) done / size) : ProgressBar.INDETERMINATE_PROGRESS;
                    String n = name;
                    long d = done;
                    Platform.runLater(() -> {
                        bar.setProgress(p);
                        status.setText(what + ": " + n + "  " + human(d) + (size > 0 ? " / " + human(size) : ""));
                    });
                }
                return !cancelRequested;
            }
        };
        io.submit(() -> {
            try {
                T result = task.call(progress);
                Platform.runLater(() -> {
                    endTransfer();
                    done.accept(result);
                });
            } catch (CancellationException e) {
                Platform.runLater(() -> {
                    endTransfer();
                    status.setText("Cancelled");
                    refresh();
                });
            } catch (Exception e) {
                Platform.runLater(() -> {
                    endTransfer();
                    status.setText(message(e));
                    Dialogs.message(owner.get(), Alert.AlertType.ERROR, what + " failed", message(e));
                    refresh();
                });
            }
        });
    }

    private void endTransfer() {
        progressBox.setVisible(false);
        setBusy(false, "");
    }

    private void setBusy(boolean b, String what) {
        busy = b;
        if (b) status.setText(what);
        updateEnablement();
    }

    private void updateEnablement() {
        boolean off = fs == null || busy;
        table.setDisable(fs == null);
        path.setDisable(off);
        toolButtons.forEach(b -> b.setDisable(off));
    }

    private void closeFileSystem() {
        RemoteFileSystem f = fs;
        fs = null;
        if (f != null) io.submit(f::close);
    }

    /** A new folder under jterm's temporary folder, emptied when jterm starts and exits. */
    private static Path transferFolder() {
        Path p = transfersRoot().resolve(UUID.randomUUID().toString().substring(0, 8));
        try {
            Files.createDirectories(p);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot create " + p, e);
        }
        return p;
    }

    private static Path transfersRoot() {
        return AppPaths.tempDir().resolve("transfers");
    }

    /** Deletes the files downloaded for drags and local views (best effort: files still open are left). */
    public static void purgeTransfers() {
        Path root = transfersRoot();
        if (!Files.isDirectory(root)) return;
        try (Stream<Path> all = Files.walk(root)) {
            all.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // in use
                }
            });
        } catch (IOException ignored) {
            // best effort
        }
    }

    // ================================================================================================================

    private static Button tool(String text, String tip, Runnable action) {
        Button b = new Button(text);
        b.setTooltip(new Tooltip(tip));
        b.setFocusTraversable(false);
        b.setOnAction(e -> action.run());
        return b;
    }

    private static MenuItem item(String text, Runnable action) {
        MenuItem mi = new MenuItem(text);
        mi.setOnAction(e -> action.run());
        return mi;
    }

    private static String describe(List<String> names) {
        return names.size() == 1 ? "\"" + names.get(0) + "\"" : names.size() + " items";
    }

    private static String message(Exception e) {
        Throwable t = e;
        while (t.getCause() != null && (t.getMessage() == null || t instanceof java.util.concurrent.ExecutionException)) {
            t = t.getCause();
        }
        return t.getMessage() == null ? t.toString() : t.getMessage();
    }

    static String human(long bytes) {
        if (bytes < 1024) return bytes + " B";
        String[] units = {"KB", "MB", "GB", "TB"};
        double v = bytes;
        int i = -1;
        while (v >= 1024 && i < units.length - 1) {
            v /= 1024;
            i++;
        }
        return String.format(Locale.ROOT, v < 10 ? "%.1f %s" : "%.0f %s", v, units[i]);
    }

    /** For tests: the folder shown and its entries. */
    String currentFolder() {
        return cwd;
    }

    List<RemoteFile> entries() {
        return new ArrayList<>(items);
    }
}
