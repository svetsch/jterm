package jterm.ui;

import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.Spinner;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.cell.CheckBoxListCell;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import jterm.putty.PuttyLocator;
import jterm.store.AppSettings;

import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;

final class Dialogs {

    private Dialogs() {
    }

    static void error(Window owner, String header, Throwable t) {
        Alert a = new Alert(Alert.AlertType.ERROR);
        a.initOwner(owner);
        a.setTitle("jterm");
        a.setHeaderText(header);
        a.setContentText(t.getMessage() == null ? t.toString() : t.getMessage());
        StringWriter sw = new StringWriter();
        t.printStackTrace(new PrintWriter(sw));
        TextArea details = new TextArea(sw.toString());
        details.setEditable(false);
        details.setPrefRowCount(12);
        a.getDialogPane().setExpandableContent(details);
        a.showAndWait();
    }

    static void message(Window owner, Alert.AlertType type, String header, String text) {
        Alert a = new Alert(type);
        a.initOwner(owner);
        a.setTitle("jterm");
        a.setHeaderText(header);
        a.setContentText(text);
        a.showAndWait();
    }

    static boolean confirm(Window owner, String header, String text) {
        Alert a = new Alert(Alert.AlertType.CONFIRMATION, text, ButtonType.OK, ButtonType.CANCEL);
        a.initOwner(owner);
        a.setTitle("jterm");
        a.setHeaderText(header);
        return a.showAndWait().filter(b -> b == ButtonType.OK).isPresent();
    }

    /** @return SAVE, DISCARD or CANCEL */
    static ButtonType unsavedChanges(Window owner, String profileName) {
        ButtonType save = new ButtonType("Save", ButtonBar.ButtonData.YES);
        ButtonType discard = new ButtonType("Discard", ButtonBar.ButtonData.NO);
        Alert a = new Alert(Alert.AlertType.CONFIRMATION, "Save the changes made to \"" + profileName + "\"?",
                save, discard, ButtonType.CANCEL);
        a.initOwner(owner);
        a.setTitle("jterm");
        a.setHeaderText("Unsaved changes");
        ButtonType r = a.showAndWait().orElse(ButtonType.CANCEL);
        return r == save ? ButtonType.YES : r == discard ? ButtonType.NO : ButtonType.CANCEL;
    }

    /** Edits settings in place; @return true when OK was pressed. */
    static boolean settings(Window owner, AppSettings s) {
        Dialog<ButtonType> d = new Dialog<>();
        d.initOwner(owner);
        d.setTitle("Settings");
        d.setHeaderText("jterm settings");
        d.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        TextField putty = new TextField(s.puttyPath);
        putty.setPromptText("auto-detect");
        Label detected = new Label();
        detected.getStyleClass().add("help-text");
        Runnable refresh = () -> detected.setText(PuttyLocator.findPutty(putty.getText())
                .map(p -> "Using " + p).orElse("putty.exe not found"));
        putty.textProperty().addListener((o, a, b) -> refresh.run());
        refresh.run();
        Button browse = new Button("Browse...");
        browse.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("putty.exe", "putty.exe", "*.exe"));
            File f = fc.showOpenDialog(d.getDialogPane().getScene().getWindow());
            if (f != null) putty.setText(f.getAbsolutePath());
        });
        HBox puttyRow = new HBox(6, putty, browse);
        HBox.setHgrow(putty, Priority.ALWAYS);

        Spinner<Integer> lifetime = new Spinner<>(3, 600, s.tempFileLifetimeSeconds);
        lifetime.setEditable(true);
        TextField prefix = new TextField(s.generatedSessionPrefix);
        javafx.scene.control.ComboBox<jterm.model.Profile.RunMode> runMode = new javafx.scene.control.ComboBox<>(
                FXCollections.observableArrayList(jterm.model.Profile.RunMode.TERMINAL, jterm.model.Profile.RunMode.PUTTY));
        runMode.setValue(s.defaultRunMode == jterm.model.Profile.RunMode.PUTTY
                ? jterm.model.Profile.RunMode.PUTTY : jterm.model.Profile.RunMode.TERMINAL);
        javafx.scene.control.ComboBox<String> font = new javafx.scene.control.ComboBox<>(FXCollections.observableArrayList(
                javafx.scene.text.Font.getFamilies().stream().filter(f -> f.matches("(?i).*(mono|consol|courier|cascadia|code|fixed|lucida console|menlo).*")).toList()));
        font.setEditable(true);
        font.setValue(s.terminalFont);
        Spinner<Integer> fontSize = new Spinner<>(6, 48, Math.round(s.terminalFontSize));
        fontSize.setEditable(true);

        Form f = new Form();
        f.section("Opening profiles");
        f.row("Open profiles in", runMode, "Used by double-click / Enter when a profile's 'Open in' is "
                + "'Application default'.");
        f.section("Built-in terminal");
        f.row("Font", font);
        f.row("Font size", fontSize, "Applies to newly opened tabs.");
        f.section("PuTTY");
        f.row("putty.exe", new VBox(3, puttyRow, detected));
        f.row("Temporary file lifetime (s)", lifetime,
                "Password and remote-command files handed to PuTTY are deleted after this delay.");
        f.row("Generated session prefix", prefix,
                "Name prefix of the PuTTY saved sessions jterm writes for proxy / GSSAPI / jump host settings.");
        f.grid().setPrefWidth(620);
        d.getDialogPane().setContent(f.grid());

        if (d.showAndWait().filter(b -> b == ButtonType.OK).isEmpty()) return false;
        s.puttyPath = putty.getText().trim();
        s.defaultRunMode = runMode.getValue();
        s.terminalFont = font.getEditor().getText() == null || font.getEditor().getText().isBlank()
                ? "Consolas" : font.getEditor().getText().trim();
        s.terminalFontSize = fontSize.getValue();
        s.tempFileLifetimeSeconds = lifetime.getValue();
        if (!prefix.getText().isBlank()) s.generatedSessionPrefix = prefix.getText();
        return true;
    }

    /**
     * Lets the user pick PuTTY saved sessions to import.
     *
     * @param alreadyImported sessions already used as a base session by some profile (unchecked by default)
     */
    static Optional<List<String>> chooseSessions(Window owner, List<String> sessions, Set<String> alreadyImported) {
        Dialog<ButtonType> d = new Dialog<>();
        d.initOwner(owner);
        d.setTitle("Import PuTTY sessions");
        d.setHeaderText("Create profiles from PuTTY saved sessions.\n"
                + "Each profile keeps its session as base session, so every PuTTY setting is preserved.");
        d.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        Map<String, BooleanProperty> checks = sessions.stream().collect(Collectors.toMap(Function.identity(),
                n -> new SimpleBooleanProperty(!alreadyImported.contains(n)), (a, b) -> a, java.util.LinkedHashMap::new));
        ObservableList<String> items = FXCollections.observableArrayList(sessions);
        ListView<String> list = new ListView<>(items);
        list.setCellFactory(CheckBoxListCell.forListView(checks::get, new javafx.util.StringConverter<>() {
            @Override
            public String toString(String s) {
                return alreadyImported.contains(s) ? s + "   (already imported)" : s;
            }

            @Override
            public String fromString(String s) {
                return s;
            }
        }));
        list.setPrefSize(480, 360);
        CheckBox all = new CheckBox("Select all");
        all.setOnAction(e -> checks.values().forEach(p -> p.set(all.isSelected())));
        VBox box = new VBox(8, list, all);
        box.setPadding(new Insets(4));
        d.getDialogPane().setContent(box);
        if (sessions.isEmpty()) {
            d.getDialogPane().setContent(new Label("No PuTTY saved sessions found."));
        }
        return d.showAndWait().filter(b -> b == ButtonType.OK)
                .map(b -> sessions.stream().filter(n -> checks.get(n).get()).toList());
    }

    static void about(Window owner, Path dataFile) {
        message(owner, Alert.AlertType.INFORMATION, "jterm",
                "Terminal and PuTTY connection manager\n\nProfiles (encrypted): " + dataFile
                        + "\nJava " + System.getProperty("java.version")
                        + ", JavaFX " + System.getProperty("javafx.runtime.version"));
    }
}
