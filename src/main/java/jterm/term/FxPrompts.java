package jterm.term;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.layout.GridPane;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.function.Supplier;

/** Modal prompts callable from connection threads (they block until the user answers on the FX thread). */
public class FxPrompts {

    private final Supplier<Window> owner;
    private final String title;

    public FxPrompts(Supplier<Window> owner, String title) {
        this.owner = owner;
        this.title = title;
    }

    /** @return the secret, or null when cancelled */
    public String secret(String message) {
        return onFx(() -> {
            String[] r = fields(message, new String[]{message.endsWith(":") ? "" : "Password:"}, new boolean[]{false});
            return r == null ? null : r[0];
        });
    }

    public boolean yesNo(String message) {
        return onFx(() -> {
            Alert a = new Alert(Alert.AlertType.WARNING, message, ButtonType.YES, ButtonType.NO);
            a.initOwner(owner.get());
            a.setTitle(title);
            a.setHeaderText(title);
            a.getDialogPane().setMinWidth(560);
            a.setResizable(true);
            return a.showAndWait().filter(b -> b == ButtonType.YES).isPresent();
        });
    }

    public void message(String message) {
        onFx(() -> {
            Alert a = new Alert(Alert.AlertType.INFORMATION, message, ButtonType.OK);
            a.initOwner(owner.get());
            a.setTitle(title);
            a.setHeaderText(title);
            a.showAndWait();
            return null;
        });
    }

    /** Several prompts in one dialog (SSH keyboard-interactive). @return answers, or null when cancelled */
    public String[] fields(String header, String[] prompts, boolean[] echo) {
        return onFx(() -> {
            Dialog<ButtonType> d = new Dialog<>();
            d.initOwner(owner.get());
            d.setTitle(title);
            d.setHeaderText(header == null || header.isBlank() ? title : header);
            d.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
            GridPane grid = new GridPane();
            grid.setHgap(8);
            grid.setVgap(8);
            grid.setPadding(new Insets(12));
            List<TextInputControl> inputs = new ArrayList<>();
            for (int i = 0; i < prompts.length; i++) {
                TextInputControl input = echo[i] ? new TextField() : new PasswordField();
                input.setPrefWidth(300);
                inputs.add(input);
                String label = prompts[i] == null || prompts[i].isBlank() ? "Response:" : prompts[i].trim();
                grid.addRow(i, new Label(label), input);
            }
            d.getDialogPane().setContent(grid);
            if (!inputs.isEmpty()) {
                Node first = inputs.get(0);
                Platform.runLater(first::requestFocus);
            }
            Optional<ButtonType> r = d.showAndWait();
            if (r.filter(b -> b == ButtonType.OK).isEmpty()) return null;
            return inputs.stream().map(TextInputControl::getText).toArray(String[]::new);
        });
    }

    public static <T> T onFx(Callable<T> call) {
        try {
            if (Platform.isFxApplicationThread()) return call.call();
            FutureTask<T> task = new FutureTask<>(call);
            Platform.runLater(task);
            return task.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (ExecutionException e) {
            throw new IllegalStateException(e.getCause());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
