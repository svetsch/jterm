package jterm.store;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jterm.model.Command;
import jterm.model.Profile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;

/** Connection profiles and global commands, persisted in a master-password {@link Vault}. */
public class ProfileStore {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Document {
        public int version = 1;
        public List<Profile> profiles = new ArrayList<>();
        public List<Command> commands = new ArrayList<>();
    }

    private final Vault vault;
    private final List<Profile> profiles = new ArrayList<>();
    private List<Command> commands = new ArrayList<>();

    public ProfileStore(Vault vault) {
        this.vault = vault;
    }

    public Vault vault() {
        return vault;
    }

    /** Creates a new, empty vault protected by the password, seeded with example commands. */
    public void create(char[] password) throws IOException, GeneralSecurityException {
        vault.initialize(password);
        profiles.clear();
        commands = new ArrayList<>(defaultCommands());
        save();
    }

    public void unlock(char[] password) throws IOException {
        byte[] plain = vault.unlock(password);
        Document doc = Json.MAPPER.readValue(plain, Document.class);
        profiles.clear();
        if (doc.profiles != null) doc.profiles.stream().filter(Objects::nonNull).forEach(profiles::add);
        commands = doc.commands == null ? new ArrayList<>() : new ArrayList<>(doc.commands);
    }

    public void changePassword(char[] newPassword) throws IOException, GeneralSecurityException {
        vault.initialize(newPassword);
        save();
    }

    public synchronized void save() throws IOException {
        Document doc = new Document();
        doc.profiles = new ArrayList<>(profiles);
        doc.profiles.sort(Comparator.comparing((Profile p) -> p.group.toLowerCase())
                .thenComparing(p -> p.name.toLowerCase()));
        doc.commands = new ArrayList<>(commands);
        vault.write(Json.MAPPER.writeValueAsString(doc).getBytes(StandardCharsets.UTF_8));
    }

    public List<Profile> all() {
        return List.copyOf(profiles);
    }

    public Optional<Profile> find(String id) {
        if (id == null) return Optional.empty();
        return profiles.stream().filter(p -> p.id.equals(id)).findFirst();
    }

    /** Inserts or replaces (by id). */
    public void put(Profile profile) {
        for (int i = 0; i < profiles.size(); i++) {
            if (profiles.get(i).id.equals(profile.id)) {
                profiles.set(i, profile);
                return;
            }
        }
        profiles.add(profile);
    }

    public void putAll(Collection<Profile> list) {
        list.forEach(this::put);
    }

    public void remove(String id) {
        profiles.removeIf(p -> p.id.equals(id));
    }

    public List<String> groups() {
        TreeSet<String> groups = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        profiles.stream().map(p -> p.group).filter(g -> g != null && !g.isBlank()).forEach(groups::add);
        return List.copyOf(groups);
    }

    public List<Command> globalCommands() {
        return List.copyOf(commands);
    }

    public void setGlobalCommands(List<Command> list) {
        commands = new ArrayList<>(list);
    }

    public static List<Command> defaultCommands() {
        Command root = new Command("Root shell (sudo -i)", "sudo -i", true);
        Command update = new Command("Update packages (apt)", "sudo apt update && sudo apt upgrade", true);
        Command disk = new Command("Disk usage", "df -h", false);
        return List.of(root, update, disk);
    }
}
