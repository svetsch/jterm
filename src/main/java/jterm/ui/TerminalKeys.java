package jterm.ui;

import com.techsenger.jeditermfx.core.TerminalStarter;
import com.techsenger.jeditermfx.ui.JediTermFxWidget;
import javafx.scene.canvas.Canvas;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;

/**
 * Sends the control keys JediTermFX 1.1.0 drops under JavaFX: Ctrl+letter (Ctrl+C, Ctrl+D, Ctrl+Z...), the other
 * Ctrl+punctuation control characters, and Escape.
 * <p>
 * JediTermFX leaves control characters to its key-pressed handler, which reads {@link KeyEvent#getText()}; under
 * JavaFX that text is the plain letter ("c"), never the control character, so its key-typed handler (which gets
 * "\u0003") skips it as well, and nothing is sent. Like PuTTY, every Ctrl+letter goes to the remote side, including
 * Ctrl+L and Ctrl+F, which JediTermFX otherwise keeps for its own Clear Buffer and Find (still in the terminal's
 * right-click menu, see {@link TerminalLook#settingsProvider()}).
 */
final class TerminalKeys {

    private TerminalKeys() {
    }

    /**
     * The bytes a key sends, or null to let JediTermFX handle it. Ctrl+Shift combinations are left alone: they are
     * JediTermFX's copy / paste and jterm's shortcuts. Ctrl+Alt is AltGr on European keyboards, which types
     * characters such as @, # or \, so it is left alone too.
     */
    static byte[] controlBytes(KeyCode code, boolean ctrl, boolean shift, boolean alt, boolean meta) {
        if (code == null || alt || meta) return null;
        if (code == KeyCode.ESCAPE) return ctrl ? null : new byte[]{0x1B};
        if (!ctrl || shift) return null;
        if (code.isLetterKey() && code.getChar().length() == 1) {
            char c = code.getChar().charAt(0);
            if (c >= 'A' && c <= 'Z') return new byte[]{(byte) (c - 'A' + 1)};
        }
        return switch (code) {
            case OPEN_BRACKET -> new byte[]{0x1B};  // Ctrl+[ = Escape
            case BACK_SLASH -> new byte[]{0x1C};    // Ctrl+\ = SIGQUIT
            case CLOSE_BRACKET -> new byte[]{0x1D}; // Ctrl+]
            case DIGIT6 -> new byte[]{0x1E};        // Ctrl+^
            case MINUS -> new byte[]{0x1F};         // Ctrl+_ = undo in bash / emacs
            default -> null;
        };
    }

    /** Installs the key filter in front of the widget's terminal. */
    static void install(JediTermFxWidget widget) {
        widget.getPane().addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            // only keys typed into the terminal itself, not into the find bar
            if (!(e.getTarget() instanceof Canvas)) return;
            byte[] bytes = controlBytes(e.getCode(), e.isControlDown(), e.isShiftDown(), e.isAltDown(), e.isMetaDown());
            if (bytes == null) return;
            TerminalStarter starter = widget.getTerminalStarter();
            if (starter == null) return;
            starter.sendBytes(bytes, true);
            e.consume();
        });
    }
}
