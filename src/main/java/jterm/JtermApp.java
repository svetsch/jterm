package jterm;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.stage.Stage;
import jterm.putty.PuttyLauncher;
import jterm.putty.RegistrySessionStore;
import jterm.store.AppPaths;
import jterm.store.AppSettings;
import jterm.store.ProfileStore;
import jterm.store.Vault;
import jterm.ui.MainWindow;
import jterm.ui.UnlockDialog;

import java.util.Arrays;
import java.util.Optional;

public class JtermApp extends Application {

    @Override
    public void start(Stage stage) {
        PuttyLauncher.purgeTempFiles();
        jterm.ui.FilePanel.purgeTransfers();
        AppSettings settings = AppSettings.load(AppPaths.settingsFile());
        jterm.ui.UiTheme.install(settings);
        ProfileStore store = new ProfileStore(new Vault(AppPaths.profilesFile()));

        if (!openVault(store)) {
            Platform.exit();
            return;
        }
        new MainWindow(stage, store, settings, new RegistrySessionStore()).show();
    }

    /** Creates the vault on first start, otherwise asks for the master password. */
    private static boolean openVault(ProfileStore store) {
        if (!store.vault().exists()) {
            Optional<char[]> pw = UnlockDialog.newPassword(null, "Welcome to jterm",
                    "Choose a master password to encrypt your connection profiles.\n" + store.vault().file());
            if (pw.isEmpty()) return false;
            try {
                store.create(pw.get());
                return true;
            } catch (Exception e) {
                System.err.println("Cannot create " + store.vault().file() + ": " + e);
                return false;
            } finally {
                Arrays.fill(pw.get(), '\0');
            }
        }
        return UnlockDialog.unlock(null, store.vault().file().toString(), pw -> {
            try {
                store.unlock(pw);
                return null;
            } catch (Vault.WrongPasswordException e) {
                return "Wrong master password.";
            } catch (Exception e) {
                return e.getMessage();
            }
        });
    }

    @Override
    public void stop() {
        PuttyLauncher.purgeTempFiles();
        jterm.ui.FilePanel.purgeTransfers();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
