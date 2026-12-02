package jterm.ui;

import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.PasswordField;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import jterm.model.UserAccount;
import jterm.store.Json;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/** Edits the saved users: credentials that profiles and groups select instead of repeating them. */
final class UsersDialog {

    private final ObservableList<UserAccount> users = FXCollections.observableArrayList();
    private final ListView<UserAccount> list = new ListView<>(users);
    private final TextField name = new TextField();
    private final TextField username = new TextField();
    private final PasswordField password = new PasswordField();
    private final PasswordField sudoPassword = new PasswordField();
    private final TextField privateKey = new TextField();
    private final TextField certificate = new TextField();
    private final TextArea notes = new TextArea();
    private final List<ToggleButton> reveal = new ArrayList<>();
    private final Window owner;
    private final Function<String, List<String>> usage;
    private UserAccount shown;

    private UsersDialog(Window owner, Function<String, List<String>> usage) {
        this.owner = owner;
        this.usage = usage;
    }

    /**
     * @param usage names of the profiles and groups selecting a user id
     * @return the edited users, empty when cancelled
     */
    static Optional<List<UserAccount>> edit(Window owner, List<UserAccount> current,
                                            Function<String, List<String>> usage) {
        return new UsersDialog(owner, usage).show(current);
    }

    private Optional<List<UserAccount>> show(List<UserAccount> current) {
        current.forEach(u -> users.add(Json.copy(u, UserAccount.class)));
        users.sort((a, b) -> a.name.compareToIgnoreCase(b.name));

        list.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(UserAccount u, boolean empty) {
                super.updateItem(u, empty);
                setText(empty || u == null ? null
                        : u.name + (u.username == null || u.username.isBlank() ? "" : "  (" + u.username + ")"));
            }
        });
        list.setPlaceholder(new javafx.scene.control.Label("No saved users: click Add"));
        list.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> {
            store();
            showUser(b);
        });
        Button add = new Button("Add");
        add.setOnAction(e -> {
            store();
            UserAccount u = new UserAccount();
            u.name = uniqueName("New user");
            users.add(u);
            list.getSelectionModel().select(u);
            name.requestFocus();
            name.selectAll();
        });
        Button duplicate = new Button("Duplicate");
        duplicate.setOnAction(e -> {
            store();
            UserAccount src = list.getSelectionModel().getSelectedItem();
            UserAccount u = Json.copy(src, UserAccount.class);
            u.id = UUID.randomUUID().toString();
            u.name = uniqueName(src.name + " (copy)");
            users.add(u);
            list.getSelectionModel().select(u);
        });
        Button remove = new Button("Remove");
        remove.setOnAction(e -> {
            UserAccount u = list.getSelectionModel().getSelectedItem();
            List<String> users = usage.apply(u.id);
            if (!users.isEmpty() && !Dialogs.confirm(owner, "Remove \"" + u.name + "\"?",
                    "It is used by: " + String.join(", ", users) + ".\nThey will keep only the credentials set in "
                            + "themselves or inherited from their groups.")) {
                return;
            }
            shown = null;
            this.users.remove(u);
        });
        duplicate.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
        remove.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
        VBox left = new VBox(6, list, new HBox(6, add, duplicate, remove));
        VBox.setVgrow(list, Priority.ALWAYS);

        Form f = new Form();
        f.section("User");
        f.row("Name", name, "Shown in the profiles' \"Saved user\" list.");
        f.row("User name", username);
        f.row("Password", PasswordReveal.wrap(password, reveal), "Leave empty to be prompted.");
        sudoPassword.setPromptText("empty = use the login password");
        f.row("sudo password", PasswordReveal.wrap(sudoPassword, reveal));
        f.row("Private key file", fileField(privateKey, "PuTTY private key", "*.ppk"));
        f.row("Certificate", fileField(certificate, "Certificate", "*.pub", "*.*"));
        notes.setPrefRowCount(3);
        notes.setWrapText(true);
        f.row("Notes", notes);
        Node right = f.scrollable();
        right.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());

        SplitPane split = new SplitPane(left, right);
        split.setDividerPositions(0.32);
        split.setPrefSize(820, 440);

        Dialog<ButtonType> d = new Dialog<>();
        d.initOwner(owner);
        d.setTitle("Users");
        d.setHeaderText("Saved users can be selected in profiles and groups (Session tab). They supply the user "
                + "name, passwords, key and certificate.\nEverything is kept in the encrypted profile vault.");
        d.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        d.getDialogPane().setContent(split);
        d.setResizable(true);
        if (!users.isEmpty()) list.getSelectionModel().selectFirst();
        else showUser(null);
        if (d.showAndWait().filter(b -> b == ButtonType.OK).isEmpty()) return Optional.empty();
        store();
        return Optional.of(new ArrayList<>(users));
    }

    private void showUser(UserAccount u) {
        shown = u;
        reveal.forEach(b -> b.setSelected(false));
        name.setText(u == null ? "" : u.name);
        username.setText(u == null ? "" : nz(u.username));
        password.setText(u == null ? "" : nz(u.password));
        sudoPassword.setText(u == null ? "" : nz(u.sudoPassword));
        privateKey.setText(u == null ? "" : nz(u.privateKeyFile));
        certificate.setText(u == null ? "" : nz(u.certificateFile));
        notes.setText(u == null ? "" : nz(u.notes));
    }

    /** Copies the fields into the user being shown. */
    private void store() {
        if (shown == null) return;
        shown.name = name.getText().isBlank() ? "Unnamed user" : name.getText().trim();
        shown.username = username.getText().trim();
        shown.password = password.getText().isEmpty() ? null : password.getText();
        shown.sudoPassword = sudoPassword.getText().isEmpty() ? null : sudoPassword.getText();
        shown.privateKeyFile = privateKey.getText().trim();
        shown.certificateFile = certificate.getText().trim();
        shown.notes = notes.getText();
        list.refresh();
    }

    private Node fileField(TextField field, String description, String... extensions) {
        Button browse = new Button("Browse...");
        browse.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            fc.getExtensionFilters().add(new FileChooser.ExtensionFilter(description, extensions));
            fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("All files", "*.*"));
            File chosen = fc.showOpenDialog(owner);
            if (chosen != null) field.setText(chosen.getAbsolutePath());
        });
        HBox box = new HBox(6, field, browse);
        HBox.setHgrow(field, Priority.ALWAYS);
        return box;
    }

    private String uniqueName(String base) {
        String n = base;
        for (int i = 2; ; i++) {
            String candidate = n;
            if (users.stream().noneMatch(u -> u.name.equalsIgnoreCase(candidate))) return n;
            n = base + " " + i;
        }
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
