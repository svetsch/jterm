package jterm.ui;

import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class TerminalKeysTest {

    private static byte[] ctrl(KeyCode code) {
        return TerminalKeys.controlBytes(code, true, false, false, false);
    }

    @Test
    void ctrlLettersSendControlCharacters() {
        assertArrayEquals(new byte[]{0x03}, ctrl(KeyCode.C)); // SIGINT: stops top, ping...
        assertArrayEquals(new byte[]{0x04}, ctrl(KeyCode.D)); // end of input
        assertArrayEquals(new byte[]{0x1A}, ctrl(KeyCode.Z)); // SIGTSTP
        assertArrayEquals(new byte[]{0x01}, ctrl(KeyCode.A));
        assertArrayEquals(new byte[]{0x0C}, ctrl(KeyCode.L)); // clear screen, not JediTermFX's Clear Buffer
        assertArrayEquals(new byte[]{0x06}, ctrl(KeyCode.F)); // forward-char / page down, not Find
        assertArrayEquals(new byte[]{0x1C}, ctrl(KeyCode.BACK_SLASH));
        assertArrayEquals(new byte[]{0x1B}, ctrl(KeyCode.OPEN_BRACKET));
        assertArrayEquals(new byte[]{0x1F}, ctrl(KeyCode.MINUS));
    }

    @Test
    void escapeIsSent() {
        assertArrayEquals(new byte[]{0x1B}, TerminalKeys.controlBytes(KeyCode.ESCAPE, false, false, false, false));
        assertArrayEquals(new byte[]{0x1B}, TerminalKeys.controlBytes(KeyCode.ESCAPE, false, true, false, false));
        assertNull(TerminalKeys.controlBytes(KeyCode.ESCAPE, true, false, false, false));
    }

    @Test
    void leavesOtherKeysToTheTerminal() {
        // plain letters, Ctrl+Shift (copy / paste, jterm shortcuts), AltGr (Ctrl+Alt), Alt+letter, keys with codes
        assertNull(TerminalKeys.controlBytes(KeyCode.C, false, false, false, false));
        assertNull(TerminalKeys.controlBytes(KeyCode.C, true, true, false, false));
        assertNull(TerminalKeys.controlBytes(KeyCode.V, true, true, false, false));
        assertNull(TerminalKeys.controlBytes(KeyCode.DIGIT2, true, false, true, false));
        assertNull(TerminalKeys.controlBytes(KeyCode.B, false, false, true, false));
        assertNull(ctrl(KeyCode.UP));
        assertNull(ctrl(KeyCode.SPACE)); // JediTermFX sends NUL itself
        assertNull(ctrl(KeyCode.ENTER));
        assertNull(TerminalKeys.controlBytes(null, true, false, false, false));
    }
}
