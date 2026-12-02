package jterm.ui;

import com.techsenger.jeditermfx.core.Color;
import com.techsenger.jeditermfx.core.TerminalColor;
import com.techsenger.jeditermfx.core.TextStyle;
import com.techsenger.jeditermfx.core.emulator.ColorPalette;
import com.techsenger.jeditermfx.ui.settings.DefaultSettingsProvider;
import javafx.scene.text.Font;
import jterm.model.Profile;
import jterm.model.TerminalTheme;
import jterm.store.AppSettings;

/**
 * The effective appearance of a terminal: the profile's choices, falling back to the application defaults.
 */
public record TerminalLook(TerminalTheme theme, String fontFamily, float fontSize) {

    public static final String DEFAULT_FONT = "Consolas";

    public static TerminalLook resolve(Profile p, AppSettings s) {
        String themeName = p != null && p.terminalTheme != null && !p.terminalTheme.isBlank()
                ? p.terminalTheme : s.terminalTheme;
        TerminalTheme theme = TerminalTheme.findOrDefault(themeName);
        if (p != null) {
            theme = theme.withColors(TerminalTheme.parseHex(p.foregroundColor), TerminalTheme.parseHex(p.backgroundColor));
        }
        String font = p != null && p.fontFamily != null && !p.fontFamily.isBlank() ? p.fontFamily.trim()
                : s.terminalFont == null || s.terminalFont.isBlank() ? DEFAULT_FONT : s.terminalFont.trim();
        float size = p != null && p.fontSize >= 6 ? p.fontSize : s.terminalFontSize >= 6 ? s.terminalFontSize : 14;
        return new TerminalLook(theme, font, size);
    }

    public Font font() {
        return Font.font(fontFamily, fontSize);
    }

    public javafx.scene.paint.Color fx(int rgb) {
        return javafx.scene.paint.Color.rgb((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF);
    }

    /** JediTermFX settings for this look. */
    public DefaultSettingsProvider settingsProvider() {
        TerminalTheme t = theme;
        ColorPalette palette = new ColorPalette() {
            @Override
            protected Color getForegroundByColorIndex(int i) {
                return new Color(t.palette()[i]);
            }

            @Override
            protected Color getBackgroundByColorIndex(int i) {
                return new Color(t.palette()[i]);
            }
        };
        TerminalColor fg = rgb(t.foreground());
        TerminalColor bg = rgb(t.background());
        TextStyle selection = new TextStyle(fg, rgb(t.selectionBackground()));
        Font font = font();
        float size = fontSize;
        return new DefaultSettingsProvider() {
            @Override
            public ColorPalette getTerminalColorPalette() {
                return palette;
            }

            @Override
            public TerminalColor getDefaultForeground() {
                return fg;
            }

            @Override
            public TerminalColor getDefaultBackground() {
                return bg;
            }

            @Override
            public TextStyle getDefaultStyle() {
                return new TextStyle(fg, bg);
            }

            @Override
            public TextStyle getSelectionColor() {
                return selection;
            }

            @Override
            public boolean useInverseSelectionColor() {
                return false;
            }

            @Override
            public Font getTerminalFont() {
                return font;
            }

            @Override
            public float getTerminalFontSize() {
                return size;
            }
        };
    }

    private static TerminalColor rgb(int rgb) {
        return TerminalColor.rgb((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF);
    }
}
