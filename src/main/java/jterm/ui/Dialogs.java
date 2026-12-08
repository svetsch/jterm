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
        javafx.scene.control.ComboBox<String> font = new javafx.scene.control.ComboBox<>(
                FXCollections.observableArrayList(ProfileEditor.monospaceFamilies()));
        font.setEditable(true);
        font.setValue(s.terminalFont);
        Spinner<Integer> fontSize = new Spinner<>(6, 48, Math.round(s.terminalFontSize));
        fontSize.setEditable(true);
        javafx.scene.control.ComboBox<AppSettings.UiTheme> uiTheme = new javafx.scene.control.ComboBox<>(
                FXCollections.observableArrayList(AppSettings.UiTheme.values()));
        uiTheme.setValue(s.uiTheme);
        javafx.scene.control.ComboBox<String> termTheme = new javafx.scene.control.ComboBox<>(FXCollections
                .observableArrayList(jterm.model.TerminalTheme.BUILT_IN.stream().map(jterm.model.TerminalTheme::name).toList()));
        termTheme.setValue(jterm.model.TerminalTheme.findOrDefault(s.terminalTheme).name());
        ThemePreview preview = new ThemePreview();
        CheckBox copyOnSelect = new CheckBox("Copy selected text to the clipboard (xterm)");
        copyOnSelect.setSelected(s.copyOnSelect);
        javafx.scene.control.ComboBox<jterm.model.Profile.PasteButton> pasteButton = new javafx.scene.control.ComboBox<>(
                FXCollections.observableArrayList(jterm.model.Profile.PasteButton.MIDDLE,
                        jterm.model.Profile.PasteButton.RIGHT, jterm.model.Profile.PasteButton.MENU_ONLY));
        pasteButton.setValue(s.pasteButton == null || s.pasteButton == jterm.model.Profile.PasteButton.DEFAULT
                ? jterm.model.Profile.PasteButton.MIDDLE : s.pasteButton);
        Runnable updatePreview = () -> {
            AppSettings tmp = new AppSettings();
            tmp.terminalTheme = termTheme.getValue();
            tmp.terminalFont = font.getEditor().getText();
            tmp.terminalFontSize = fontSize.getValue() == null ? 14 : fontSize.getValue();
            preview.show(TerminalLook.resolve(null, tmp));
        };
        termTheme.valueProperty().addListener((o, a, b) -> updatePreview.run());
        font.getEditor().textProperty().addListener((o, a, b) -> updatePreview.run());
        font.valueProperty().addListener((o, a, b) -> updatePreview.run());
        fontSize.valueProperty().addListener((o, a, b) -> updatePreview.run());
        updatePreview.run();

        Form f = new Form();
        f.section("Appearance");
        f.row("Application theme", uiTheme, "Light or dark windows; 'Follow Windows' uses the Windows app mode.");
        f.section("Opening profiles");
        f.row("Open profiles in", runMode, "Used by double-click / Enter when a profile's 'Open in' is "
                + "'Application default'.");
        f.section("Built-in terminal (default for profiles)");
        f.row("Colour scheme", termTheme);
        f.row("Font", font);
        f.row("Font size", fontSize, "Profiles can override these; changes apply to newly opened tabs.");
        f.row("Preview", preview);
        f.row("Copy on select", copyOnSelect, "Selecting text (drag, double / triple click) copies it.");
        f.row("Paste with", pasteButton, "Profiles can override both. Hold Shift when a program uses the mouse.");
        javafx.scene.control.ComboBox<AppSettings.StatsPlacement> statsPlacement = new javafx.scene.control.ComboBox<>(
                FXCollections.observableArrayList(AppSettings.StatsPlacement.values()));
        statsPlacement.setValue(s.statsPlacement == null ? AppSettings.StatsPlacement.OFF : s.statsPlacement);
        Spinner<Integer> statsInterval = new Spinner<>(1, 60, Math.max(1, s.statsIntervalSeconds));
        statsInterval.setEditable(true);
        f.section("Host statistics");
        f.row("Show CPU, memory, disk, IO", statsPlacement, "For SSH connections to Linux hosts. jterm runs a small "
                + "loop reading /proc on the host, in a channel of the connection, while it is open.");
        f.row("Refresh every (s)", statsInterval);
        f.section("PuTTY");
        f.row("putty.exe", new VBox(3, puttyRow, detected));
        f.row("Temporary file lifetime (s)", lifetime,
                "Password and remote-command files handed to PuTTY are deleted after this delay.");
        f.row("Generated session prefix", prefix,
                "Name prefix of the PuTTY saved sessions jterm writes for proxy / GSSAPI / jump host settings.");
        f.grid().setPrefWidth(660);
        javafx.scene.control.ScrollPane scroll = f.scrollable();
        scroll.setPrefViewportHeight(560);
        d.getDialogPane().setContent(scroll);
        d.setResizable(true);

        if (d.showAndWait().filter(b -> b == ButtonType.OK).isEmpty()) return false;
        s.puttyPath = putty.getText().trim();
        s.defaultRunMode = runMode.getValue();
        s.terminalFont = font.getEditor().getText() == null || font.getEditor().getText().isBlank()
                ? "Consolas" : font.getEditor().getText().trim();
        s.terminalFontSize = fontSize.getValue();
        s.terminalTheme = termTheme.getValue();
        s.uiTheme = uiTheme.getValue();
        s.copyOnSelect = copyOnSelect.isSelected();
        s.pasteButton = pasteButton.getValue();
        s.tempFileLifetimeSeconds = lifetime.getValue();
        s.statsPlacement = statsPlacement.getValue();
        s.statsIntervalSeconds = statsInterval.getValue();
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
        Dialog<ButtonType> d = new Dialog<>();
        d.initOwner(owner);
        d.setTitle("About jterm");
        ButtonType copy = new ButtonType("Copy details", ButtonBar.ButtonData.LEFT);
        d.getDialogPane().getButtonTypes().addAll(copy, ButtonType.CLOSE);

        javafx.scene.image.ImageView logo = new javafx.scene.image.ImageView();
        var icon = Dialogs.class.getResourceAsStream("/jterm/icon-64.png");
        if (icon != null) logo.setImage(new javafx.scene.image.Image(icon));
        Label name = new Label("jterm");
        name.getStyleClass().add("about-name");
        Label tagline = new Label("Terminal and PuTTY connection manager");
        tagline.getStyleClass().add("help-text");
        HBox header = new HBox(14, logo, new VBox(2, name, tagline));
        header.setAlignment(javafx.geometry.Pos.CENTER_LEFT);

        String[][] rows = {
                {"Version", jterm.BuildInfo.version()},
                {"Commit", jterm.BuildInfo.commit()},
                {"Full commit id", jterm.BuildInfo.get("commit.full")},
                {"Branch", jterm.BuildInfo.get("branch")},
                {"Commit time", jterm.BuildInfo.get("commit.time")},
                {"Build time", jterm.BuildInfo.get("build.time")},
                {"Java", System.getProperty("java.version") + " (" + System.getProperty("java.vendor") + ")"},
                {"JavaFX", String.valueOf(System.getProperty("javafx.runtime.version"))},
                {"Profiles", dataFile.toString()},
        };
        javafx.scene.layout.GridPane grid = new javafx.scene.layout.GridPane();
        grid.setHgap(14);
        grid.setVgap(6);
        StringBuilder text = new StringBuilder("jterm\n");
        for (int i = 0; i < rows.length; i++) {
            Label k = new Label(rows[i][0]);
            k.getStyleClass().add("about-key");
            TextField v = new TextField(rows[i][1]);
            v.setEditable(false);
            v.getStyleClass().add("about-value");
            v.setPrefColumnCount(42);
            grid.addRow(i, k, v);
            text.append(rows[i][0]).append(": ").append(rows[i][1]).append('\n');
        }
        VBox box = new VBox(16, header, grid);
        box.setPadding(new Insets(16));
        d.getDialogPane().setContent(box);
        Button copyButton = (Button) d.getDialogPane().lookupButton(copy);
        copyButton.addEventFilter(javafx.event.ActionEvent.ACTION, e -> {
            javafx.scene.input.ClipboardContent c = new javafx.scene.input.ClipboardContent();
            c.putString(text.toString());
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(c);
            copyButton.setText("Copied");
            e.consume();
        });
        d.showAndWait();
    }
}
