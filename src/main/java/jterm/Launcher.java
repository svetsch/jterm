package jterm;

/**
 * Entry point for the class path (shaded jar): a main class that does not extend Application, so the JavaFX
 * runtime does not need to be on the module path.
 */
public final class Launcher {

    private Launcher() {
    }

    public static void main(String[] args) {
        System.setProperty("org.slf4j.simpleLogger.defaultLogLevel", "warn");
        JtermApp.main(args);
    }
}
