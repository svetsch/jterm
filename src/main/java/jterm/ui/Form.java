package jterm.ui;

import javafx.geometry.HPos;
import javafx.geometry.Insets;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/** Two-column label / field form with section headers and help text. */
public class Form {

    private final GridPane grid = new GridPane();
    private int row;

    public Form() {
        grid.getStyleClass().add("form");
        grid.setHgap(10);
        grid.setVgap(7);
        grid.setPadding(new Insets(14));
        ColumnConstraints labels = new ColumnConstraints();
        labels.setMinWidth(190);
        labels.setHalignment(HPos.RIGHT);
        ColumnConstraints fields = new ColumnConstraints();
        fields.setHgrow(Priority.ALWAYS);
        fields.setFillWidth(true);
        grid.getColumnConstraints().addAll(labels, fields);
    }

    /** @return the header node, so callers can hide it together with its rows */
    public Node section(String title) {
        Label l = new Label(title);
        l.getStyleClass().add("section-header");
        VBox box = new VBox(2, l, new Separator());
        if (row > 0) box.setPadding(new Insets(10, 0, 0, 0));
        grid.add(box, 0, row++, 2, 1);
        box.managedProperty().bind(box.visibleProperty());
        return box;
    }

    /** Adds a row and returns the label so callers can bind its visibility. */
    public Label row(String label, Node field) {
        return row(label, field, null);
    }

    public Label row(String label, Node field, String help) {
        Label l = new Label(label);
        l.setLabelFor(field);
        GridPane.setValignment(l, VPos.TOP);
        l.setPadding(new Insets(4, 0, 0, 0));
        Node content = field;
        if (help != null) {
            Label h = new Label(help);
            h.getStyleClass().add("help-text");
            h.setWrapText(true);
            content = new VBox(3, field, h);
            Tooltip.install(l, new Tooltip(help));
        }
        grid.add(l, 0, row);
        grid.add(content, 1, row++);
        GridPane.setHgrow(content, Priority.ALWAYS);
        // hide the whole row together with its field
        l.visibleProperty().bind(field.visibleProperty());
        l.managedProperty().bind(field.visibleProperty());
        if (content != field) content.visibleProperty().bind(field.visibleProperty());
        content.managedProperty().bind(field.visibleProperty());
        return l;
    }

    public void note(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("help-text");
        l.setWrapText(true);
        grid.add(l, 0, row++, 2, 1);
    }

    public void full(Node node) {
        grid.add(node, 0, row++, 2, 1);
        GridPane.setHgrow(node, Priority.ALWAYS);
    }

    public GridPane grid() {
        return grid;
    }

    public ScrollPane scrollable() {
        ScrollPane sp = new ScrollPane(grid);
        sp.setFitToWidth(true);
        sp.getStyleClass().add("form-scroll");
        return sp;
    }

    public static HBox hbox(Node... nodes) {
        HBox box = new HBox(6, nodes);
        for (Node n : nodes) {
            if (n instanceof javafx.scene.control.TextField) HBox.setHgrow(n, Priority.ALWAYS);
        }
        return box;
    }
}
