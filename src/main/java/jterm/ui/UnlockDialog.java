package jterm.ui;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.layout.GridPane;
import javafx.stage.Window;

import java.util.Optional;
import java.util.function.Predicate;

/** Master password prompts. */
public final class UnlockDialog {

    public static final int MIN_LENGTH = 8;

    private UnlockDialog() {
    }

    /**
     * Asks for the master password until {@code unlock} accepts it.
     *
     * @param unlock returns null on success, or an error message to show
     * @return false when the user cancelled
     */
    public static boolean unlock(Window owner, String file, java.util.function.Function<char[], String> unlock) {
        String error = null;
        while (true) {
            Dialog<ButtonType> d = dialog(owner, "Unlock jterm", "Enter the master password to open your profiles.\n" + file);
            PasswordField pw = new PasswordField();
            pw.setPrefWidth(300);
            Label err = errorLabel(error);
            GridPane g = grid();
            g.addRow(0, new Label("Master password:"), pw);
            g.add(err, 1, 1);
            d.getDialogPane().setContent(g);
            Platform.runLater(pw::requestFocus);
            if (d.showAndWait().filter(b -> b == ButtonType.OK).isEmpty()) return false;
            char[] chars = pw.getText().toCharArray();
            pw.clear();
            error = unlock.apply(chars);
            java.util.Arrays.fill(chars, '\0');
            if (error == null) return true;
        }
    }

    /** Asks for a new password twice. */
    public static Optional<char[]> newPassword(Window owner, String title, String header) {
        Dialog<ButtonType> d = dialog(owner, title, header + "\n\nThe password encrypts every profile, password and "
                + "command. It cannot be recovered: if you lose it, your profiles are lost.");
        PasswordField pw = new PasswordField();
        PasswordField confirm = new PasswordField();
        pw.setPrefWidth(300);
        Label err = errorLabel(null);
        GridPane g = grid();
        g.addRow(0, new Label("Master password:"), pw);
        g.addRow(1, new Label("Confirm:"), confirm);
        g.add(err, 1, 2);
        d.getDialogPane().setContent(g);
        Button ok = (Button) d.getDialogPane().lookupButton(ButtonType.OK);
        Predicate<String> strongEnough = s -> s.length() >= MIN_LENGTH;
        ok.addEventFilter(javafx.event.ActionEvent.ACTION, e -> {
            if (!strongEnough.test(pw.getText())) {
                err.setText("Use at least " + MIN_LENGTH + " characters.");
                e.consume();
            } else if (!pw.getText().equals(confirm.getText())) {
                err.setText("The two passwords differ.");
                e.consume();
            }
        });
        Platform.runLater(pw::requestFocus);
        if (d.showAndWait().filter(b -> b == ButtonType.OK).isEmpty()) return Optional.empty();
        char[] chars = pw.getText().toCharArray();
        pw.clear();
        confirm.clear();
        return Optional.of(chars);
    }

    private static Dialog<ButtonType> dialog(Window owner, String title, String header) {
        Dialog<ButtonType> d = new Dialog<>();
        if (owner != null) d.initOwner(owner);
        d.setTitle(title);
        d.setHeaderText(header);
        d.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        d.getDialogPane().getStylesheets().add(UnlockDialog.class.getResource("/jterm/app.css").toExternalForm());
        return d;
    }

    private static GridPane grid() {
        GridPane g = new GridPane();
        g.setHgap(10);
        g.setVgap(10);
        g.setPadding(new Insets(14));
        return g;
    }

    private static Label errorLabel(String text) {
        Label l = new Label(text == null ? "" : text);
        l.getStyleClass().add("error-text");
        return l;
    }
}
