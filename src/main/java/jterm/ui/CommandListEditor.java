package jterm.ui;

import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import jterm.model.Command;
import jterm.store.Json;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** Table + form to edit a list of predefined commands. */
public class CommandListEditor {

    private final ObservableList<Command> items = FXCollections.observableArrayList();
    private final TableView<Command> table = new TableView<>(items);
    private final TextField name = new TextField();
    private final TextArea text = new TextArea();
    private final CheckBox appendEnter = new CheckBox("Press Enter after the command");
    private final CheckBox autoPassword = new CheckBox("Type the sudo password at the next password prompt");
    private final CheckBox showAsButton = new CheckBox("Show as a button in the terminal toolbar");
    private final TextField promptPattern = new TextField();
    private final Spinner<Integer> timeout = new Spinner<>(1, 600, 20);
    private final Label error = new Label();
    private final List<Runnable> listeners = new ArrayList<>();
    private final VBox root;

    public CommandListEditor() {
        TableColumn<Command, String> cName = new TableColumn<>("Name");
        cName.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().name));
        cName.setPrefWidth(180);
        TableColumn<Command, String> cText = new TableColumn<>("Command");
        cText.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().text.replace("\n", " ⏎ ")));
        TableColumn<Command, String> cAuto = new TableColumn<>("Auto password");
        cAuto.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().autoPassword ? "yes" : ""));
        cAuto.setPrefWidth(110);
        TableColumn<Command, String> cButton = new TableColumn<>("Button");
        cButton.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().showAsButton ? "yes" : ""));
        cButton.setPrefWidth(70);
        table.getColumns().addAll(List.of(cName, cText, cAuto, cButton));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPrefHeight(170);
        table.setPlaceholder(new Label("No commands"));
        table.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> show(b));

        text.setPrefRowCount(3);
        text.setPromptText("e.g. sudo systemctl restart nginx   ({user}, {host}, {port} are replaced)");
        name.setPromptText("menu and button label");
        promptPattern.setPromptText("regular expression matched against the end of the output");
        timeout.setEditable(true);
        error.getStyleClass().add("error-text");

        Button add = new Button("Add new");
        add.setOnAction(e -> addNew());
        Button apply = new Button("Apply changes");
        apply.disableProperty().bind(table.getSelectionModel().selectedItemProperty().isNull());
        apply.setOnAction(e -> applyToSelected());
        Button remove = new Button("Remove");
        remove.disableProperty().bind(table.getSelectionModel().selectedItemProperty().isNull());
        remove.setOnAction(e -> {
            items.remove(table.getSelectionModel().getSelectedItem());
            fire();
        });
        Button up = new Button("▲");
        up.setOnAction(e -> move(-1));
        Button down = new Button("▼");
        down.setOnAction(e -> move(1));
        Button sudo = new Button("Add sudo template");
        sudo.setOnAction(e -> {
            Command c = new Command("sudo", "sudo ", true);
            c.appendEnter = false;
            c.showAsButton = true;
            c.promptTimeoutSeconds = 120; // time to finish typing the command
            items.add(c);
            table.getSelectionModel().select(c);
            fire();
        });
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox buttons = new HBox(6, add, apply, remove, up, down, spacer, sudo);

        Form f = new Form();
        f.grid().setPadding(new javafx.geometry.Insets(6, 0, 0, 0));
        f.row("Name", name);
        f.row("Command", text);
        f.row("", appendEnter);
        f.row("", showAsButton);
        f.row("", autoPassword);
        f.row("Password prompt", promptPattern);
        f.row("Prompt timeout (s)", timeout);
        promptPattern.disableProperty().bind(autoPassword.selectedProperty().not());
        timeout.disableProperty().bind(autoPassword.selectedProperty().not());
        root = new VBox(6, table, buttons, f.grid(), error);
        show(null);
    }

    public Node node() {
        return root;
    }

    public void onChange(Runnable r) {
        listeners.add(r);
    }

    public void setCommands(List<Command> commands) {
        items.setAll(commands.stream().map(c -> Json.copy(c, Command.class)).toList());
        show(null);
    }

    public List<Command> getCommands() {
        return new ArrayList<>(items);
    }

    private void show(Command c) {
        Command v = c == null ? new Command() : c;
        name.setText(v.name);
        text.setText(v.text);
        appendEnter.setSelected(v.appendEnter);
        autoPassword.setSelected(v.autoPassword);
        showAsButton.setSelected(v.showAsButton);
        promptPattern.setText(v.promptPattern);
        timeout.getValueFactory().setValue(v.promptTimeoutSeconds);
        error.setText("");
    }

    private boolean fill(Command c) {
        if (text.getText().isBlank()) {
            error.setText("Enter the command text.");
            return false;
        }
        try {
            Pattern.compile(promptPattern.getText());
        } catch (PatternSyntaxException ex) {
            error.setText("Invalid prompt pattern: " + ex.getDescription());
            return false;
        }
        error.setText("");
        c.name = name.getText().trim();
        c.text = text.getText();
        c.appendEnter = appendEnter.isSelected();
        c.autoPassword = autoPassword.isSelected();
        c.showAsButton = showAsButton.isSelected();
        c.promptPattern = promptPattern.getText().isBlank() ? Command.DEFAULT_PROMPT_PATTERN : promptPattern.getText();
        c.promptTimeoutSeconds = timeout.getValue();
        return true;
    }

    private void addNew() {
        Command c = new Command();
        if (!fill(c)) return;
        items.add(c);
        table.getSelectionModel().select(c);
        fire();
    }

    private void applyToSelected() {
        Command sel = table.getSelectionModel().getSelectedItem();
        if (sel == null) return;
        Command edited = Json.copy(sel, Command.class);
        if (!fill(edited)) return;
        int i = items.indexOf(sel);
        items.set(i, edited);
        table.getSelectionModel().select(i);
        fire();
    }

    private void move(int delta) {
        int i = table.getSelectionModel().getSelectedIndex();
        int j = i + delta;
        if (i < 0 || j < 0 || j >= items.size()) return;
        Command c = items.remove(i);
        items.add(j, c);
        table.getSelectionModel().select(j);
        fire();
    }

    private void fire() {
        listeners.forEach(Runnable::run);
    }
}
