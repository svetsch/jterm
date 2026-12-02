package jterm.ui;

import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.WinReg;
import javafx.collections.ListChangeListener;
import javafx.scene.Scene;
import javafx.stage.Window;
import jterm.store.AppSettings;

import java.util.List;
import java.util.Objects;

/** Applies jterm's stylesheets (light or dark) to every window, including alerts and dialogs. */
public final class UiTheme {

    private static final String APP_CSS = css("app.css");
    private static final String DARK_CSS = css("dark.css");
    private static AppSettings settings;

    private UiTheme() {
    }

    /** Call once at startup, before the first window is shown. */
    public static void install(AppSettings s) {
        settings = s;
        Window.getWindows().addListener((ListChangeListener<Window>) change -> {
            while (change.next()) {
                for (Window w : change.getAddedSubList()) {
                    style(w.getScene());
                    w.sceneProperty().addListener((o, a, b) -> style(b));
                }
            }
        });
    }

    /** Re-applies the theme to all open windows (after a settings change). */
    public static void refresh() {
        for (Window w : List.copyOf(Window.getWindows())) style(w.getScene());
    }

    public static boolean isDark() {
        if (settings == null) return false;
        return switch (settings.uiTheme) {
            case DARK -> true;
            case LIGHT -> false;
            case SYSTEM -> windowsUsesDarkApps();
        };
    }

    private static void style(Scene scene) {
        if (scene == null) return;
        var sheets = scene.getStylesheets();
        if (!sheets.contains(APP_CSS)) sheets.add(APP_CSS);
        sheets.remove(DARK_CSS);
        if (isDark()) sheets.add(DARK_CSS);
    }

    private static boolean windowsUsesDarkApps() {
        try {
            String key = "Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize";
            return Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, key, "AppsUseLightTheme")
                    && Advapi32Util.registryGetIntValue(WinReg.HKEY_CURRENT_USER, key, "AppsUseLightTheme") == 0;
        } catch (Throwable e) {
            return false;
        }
    }

    private static String css(String name) {
        return Objects.requireNonNull(UiTheme.class.getResource("/jterm/" + name), name).toExternalForm();
    }
}
