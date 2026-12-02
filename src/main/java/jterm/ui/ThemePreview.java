package jterm.ui;

import javafx.geometry.Insets;
import javafx.scene.layout.Background;
import javafx.scene.layout.BackgroundFill;
import javafx.scene.layout.CornerRadii;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

/** A small sample terminal drawn with a {@link TerminalLook}. */
public class ThemePreview extends VBox {

    public ThemePreview() {
        setPadding(new Insets(10, 12, 10, 12));
        setSpacing(8);
        setMaxWidth(520);
        getStyleClass().add("theme-preview");
    }

    public void show(TerminalLook look) {
        getChildren().clear();
        int[] p = look.theme().palette();
        setBackground(new Background(new BackgroundFill(look.fx(look.theme().background()), new CornerRadii(6), Insets.EMPTY)));
        TextFlow line1 = new TextFlow(
                t(look, "bob@web", p[10], true), t(look, ":", look.theme().foreground(), false),
                t(look, "~/app", p[12], true), t(look, "$ ls -l --color", look.theme().foreground(), false));
        TextFlow line2 = new TextFlow(
                t(look, "drwxr-xr-x ", look.theme().foreground(), false), t(look, "logs", p[12], true),
                t(look, "  run.sh", p[10], true), t(look, "  error.txt", p[9], false),
                t(look, "  notes", p[11], false));
        TextFlow line3 = new TextFlow(t(look, "[sudo] password for bob: ", look.theme().foreground(), false),
                t(look, "▌", look.theme().foreground(), false));
        HBox swatches = new HBox(3);
        for (int i = 0; i < 16; i++) {
            Rectangle r = new Rectangle(18, 12, look.fx(p[i]));
            r.setArcWidth(3);
            r.setArcHeight(3);
            swatches.getChildren().add(r);
        }
        getChildren().addAll(line1, line2, line3, swatches);
    }

    private static Text t(TerminalLook look, String s, int rgb, boolean bold) {
        Text t = new Text(s);
        t.setFill(look.fx(rgb));
        t.setFont(bold ? javafx.scene.text.Font.font(look.fontFamily(), javafx.scene.text.FontWeight.BOLD,
                look.fontSize()) : look.font());
        return t;
    }
}
