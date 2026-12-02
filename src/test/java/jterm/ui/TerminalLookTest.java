package jterm.ui;

import jterm.BuildInfo;
import jterm.model.Profile;
import jterm.model.TerminalTheme;
import jterm.store.AppSettings;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TerminalLookTest {

    @Test
    void profileOverridesApplicationDefaults() {
        AppSettings s = new AppSettings();
        s.terminalTheme = "Nord";
        s.terminalFont = "Consolas";
        s.terminalFontSize = 13;

        Profile p = new Profile();
        TerminalLook inherited = TerminalLook.resolve(p, s);
        assertEquals("Nord", inherited.theme().name());
        assertEquals("Consolas", inherited.fontFamily());
        assertEquals(13f, inherited.fontSize());

        p.terminalTheme = "Solarized Light";
        p.backgroundColor = "#101010";
        p.fontFamily = "Cascadia Mono";
        p.fontSize = 16;
        TerminalLook own = TerminalLook.resolve(p, s);
        assertEquals("Solarized Light", own.theme().name());
        assertEquals(0x101010, own.theme().background());
        assertEquals(0x657B83, own.theme().foreground(), "foreground stays the scheme's");
        assertTrue(own.theme().dark(), "a dark background override makes the look dark");
        assertEquals("Cascadia Mono", own.fontFamily());
        assertEquals(16f, own.fontSize());
    }

    @Test
    void clipboardBehaviourDefaultsToXtermAndProfilesOverride() {
        AppSettings s = new AppSettings();
        Profile p = new Profile();
        TerminalLook xterm = TerminalLook.resolve(p, s);
        assertTrue(xterm.copyOnSelect());
        assertEquals(Profile.PasteButton.MIDDLE, xterm.pasteButton());
        assertTrue(xterm.settingsProvider().copyOnSelect());
        assertTrue(xterm.settingsProvider().pasteOnMiddleMouseClick());

        p.copyOnSelect = Profile.Toggle.OFF;
        p.pasteButton = Profile.PasteButton.RIGHT;
        TerminalLook putty = TerminalLook.resolve(p, s);
        assertFalse(putty.copyOnSelect());
        assertEquals(Profile.PasteButton.RIGHT, putty.pasteButton());
        assertFalse(putty.settingsProvider().pasteOnMiddleMouseClick(), "right-click paste is handled by jterm");

        s.copyOnSelect = false;
        s.pasteButton = Profile.PasteButton.MENU_ONLY;
        TerminalLook menu = TerminalLook.resolve(new Profile(), s);
        assertFalse(menu.copyOnSelect());
        assertEquals(Profile.PasteButton.MENU_ONLY, menu.pasteButton());
    }

    @Test
    void unknownSchemeFallsBackToDefault() {
        AppSettings s = new AppSettings();
        s.terminalTheme = "does not exist";
        assertEquals(TerminalTheme.DEFAULT_NAME, TerminalLook.resolve(null, s).theme().name());
    }

    @Test
    void builtInThemesAreComplete() {
        for (TerminalTheme t : TerminalTheme.BUILT_IN) {
            assertEquals(16, t.palette().length, t.name());
            assertEquals(t.dark(), TerminalTheme.luminance(t.background()) < 0.5, t.name());
        }
        assertFalse(TerminalTheme.find("Solarized Light").orElseThrow().dark());
    }

    @Test
    void hexParsing() {
        assertEquals(0xFFB000, TerminalTheme.parseHex("#ffb000"));
        assertEquals(0x0C0C0C, TerminalTheme.parseHex("0C0C0C"));
        assertNull(TerminalTheme.parseHex(""));
        assertNull(TerminalTheme.parseHex("#12"));
        assertEquals("#00FF00", TerminalTheme.toHex(0x00FF00));
    }

    @Test
    void buildInfoIsFilteredFromThePom() {
        assertFalse(BuildInfo.version().contains("${"));
        assertFalse(BuildInfo.version().equals("unknown"));
    }
}
