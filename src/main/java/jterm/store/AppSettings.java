package jterm.store;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

@JsonIgnoreProperties(ignoreUnknown = true)
public class AppSettings {

    /** Full path to putty.exe; empty = auto-detect. */
    public String puttyPath = "";
    /** Seconds before the temporary password / command files given to PuTTY are deleted. */
    public int tempFileLifetimeSeconds = 20;
    /** Prefix of the PuTTY saved sessions jterm generates. */
    public String generatedSessionPrefix = "jterm - ";

    /** Where profiles open when their run mode is "Application default". */
    public jterm.model.Profile.RunMode defaultRunMode = jterm.model.Profile.RunMode.TERMINAL;
    public float terminalFontSize = 14;
    /** Default terminal colour scheme (profiles may override it). */
    public String terminalTheme = jterm.model.TerminalTheme.DEFAULT_NAME;
    /** xterm-style: selecting text in a terminal copies it to the clipboard. */
    public boolean copyOnSelect = true;
    /** Mouse button that pastes in terminals (DEFAULT is treated as MIDDLE). */
    public jterm.model.Profile.PasteButton pasteButton = jterm.model.Profile.PasteButton.MIDDLE;
    /** Light / dark application windows. */
    public UiTheme uiTheme = UiTheme.SYSTEM;

    public enum UiTheme {
        SYSTEM("Follow Windows"), LIGHT("Light"), DARK("Dark");

        public final String label;

        UiTheme(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }
    public String terminalFont = "Consolas";

    public double windowWidth = 1280;
    public double windowHeight = 820;
    public double dividerPosition = 0.27;
    /** The profile tree on the left is shown (it can be collapsed to give the terminals the whole width). */
    public boolean showProfiles = true;
    /** Size of the profile / group editor dialog. */
    public double editorWidth = 980;
    public double editorHeight = 700;
    /** The remote file panel is shown under the profile list. */
    public boolean showFiles;
    /** Height share of the profile list when the file panel is shown under it. */
    public double filesDividerPosition = 0.5;
    /** The whole left column (profile list and file panel) is folded away to give the terminals the full width. */
    public boolean sidebarCollapsed;
    /** Width of the left column in pixels when it was last shown (0 = unknown: {@link #dividerPosition} is used). */
    public double sidebarWidth;

    /** Where the CPU / memory / disk / IO widget of SSH connections is shown. */
    public StatsPlacement statsPlacement = StatsPlacement.OFF;
    /** Seconds between two readings of a host's statistics. */
    public int statsIntervalSeconds = 3;

    public enum StatsPlacement {
        OFF("Off"), TOOLBAR("In the connection toolbar"), STATUS_BAR("In the status bar");

        public final String label;

        StatsPlacement(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public static AppSettings load(Path file) {
        try {
            if (Files.exists(file)) return Json.MAPPER.readValue(file.toFile(), AppSettings.class);
        } catch (IOException e) {
            System.err.println("Cannot read settings, using defaults: " + e.getMessage());
        }
        return new AppSettings();
    }

    public void save(Path file) throws IOException {
        Json.writeAtomically(file, this);
    }
}
