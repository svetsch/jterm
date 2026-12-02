package jterm.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.UUID;

/**
 * A saved user: credentials that profiles and groups select instead of repeating them.
 * A profile's own credential fields override the user's.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class UserAccount {

    public String id = UUID.randomUUID().toString();
    /** Display name, e.g. "admin (prod)". */
    public String name = "New user";
    public String username = "";
    public String password;
    /** Password typed at sudo prompts; empty = the login password. */
    public String sudoPassword;
    public String privateKeyFile = "";
    public String certificateFile = "";
    public String notes = "";

    @Override
    public String toString() {
        return name;
    }
}
