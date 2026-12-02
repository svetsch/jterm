package jterm.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.UUID;

/**
 * A predefined command sent to a terminal tab. {user}, {host} and {port} are replaced by the profile's values.
 * With {@link #autoPassword}, the next password prompt matching {@link #promptPattern} that appears within
 * {@link #promptTimeoutSeconds} is answered with the profile's sudo password.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class Command {

    /** Matches sudo's prompt ("[sudo] password for bob:"), su's and generic "Password:" prompts at line end. */
    public static final String DEFAULT_PROMPT_PATTERN =
            "(?i)(\\[sudo\\] password for [^\\r\\n]*:|password( for [^\\r\\n:]*)?:|passwort[^\\r\\n:]*:|mot de passe[^\\r\\n:]*:)\\s*$";

    public String id = UUID.randomUUID().toString();
    public String name = "";
    /** Text sent to the terminal; several lines are sent one after the other. */
    public String text = "";
    /** Press Enter after the text. */
    public boolean appendEnter = true;
    /** Answer the next password prompt with the sudo password. */
    public boolean autoPassword;
    public String promptPattern = DEFAULT_PROMPT_PATTERN;
    public int promptTimeoutSeconds = 20;
    /** Also shown as a button in the terminal tabs' toolbar (always in the Commands menu). */
    public boolean showAsButton;

    public Command() {
    }

    public Command(String name, String text, boolean autoPassword) {
        this.name = name;
        this.text = text;
        this.autoPassword = autoPassword;
    }

    /** Replaces {user}, {host} and {port}. */
    public String expand(Profile p) {
        return text.replace("{user}", p.username == null ? "" : p.username)
                .replace("{host}", p.host == null ? "" : p.host)
                .replace("{port}", p.port == null ? String.valueOf(p.protocol == null ? 22 : p.protocol.defaultPort) : String.valueOf(p.port));
    }

    @Override
    public String toString() {
        return name.isBlank() ? text : name;
    }
}
