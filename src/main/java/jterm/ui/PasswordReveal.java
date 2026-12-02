package jterm.ui;

import javafx.scene.Node;
import javafx.scene.control.Control;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

import java.util.List;

/** A "Show" toggle next to a password field that swaps it for a plain text field sharing the same text. */
final class PasswordReveal {

    private PasswordReveal() {
    }

    /**
     * @param registry receives the toggle, so callers can mask every password again (setSelected(false))
     */
    static Node wrap(PasswordField field, List<ToggleButton> registry) {
        TextField plain = new TextField();
        plain.textProperty().bindBidirectional(field.textProperty());
        plain.promptTextProperty().bind(field.promptTextProperty());
        plain.disableProperty().bind(field.disableProperty());
        ToggleButton show = new ToggleButton("Show");
        show.setTooltip(new Tooltip("Show or hide the password"));
        show.setFocusTraversable(false);
        show.setMinWidth(Control.USE_PREF_SIZE);
        show.disableProperty().bind(field.disableProperty());
        plain.visibleProperty().bind(show.selectedProperty());
        plain.managedProperty().bind(show.selectedProperty());
        field.visibleProperty().bind(show.selectedProperty().not());
        field.managedProperty().bind(show.selectedProperty().not());
        HBox box = Form.hbox(field, plain, show);
        HBox.setHgrow(box, Priority.ALWAYS);
        show.selectedProperty().addListener((o, was, now) -> {
            show.setText(now ? "Hide" : "Show");
            TextField target = now ? plain : field;
            if (field.isFocused() || plain.isFocused()) {
                target.requestFocus();
                target.end();
            }
        });
        if (registry != null) registry.add(show);
        return box;
    }
}
