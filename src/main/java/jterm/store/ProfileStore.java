package jterm.store;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jterm.model.Command;
import jterm.model.Profile;
import jterm.model.UserAccount;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Connection profiles, profile groups, saved users and global commands, persisted in a master-password
 * {@link Vault}.
 * <p>
 * Groups are stored as {@link Profile} objects too: their options are the defaults of the profiles and groups
 * inside them (see {@link Inheritance}). {@link #resolve(Profile)} gives the options a profile connects with.
 */
public class ProfileStore {

    public static final int VERSION = 2;

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Document {
        public int version = VERSION;
        public List<Profile> profiles = new ArrayList<>();
        public List<Profile> groups = new ArrayList<>();
        public List<UserAccount> users = new ArrayList<>();
        public List<Command> commands = new ArrayList<>();
    }

    private final Vault vault;
    private final List<Profile> profiles = new ArrayList<>();
    private final List<Profile> groups = new ArrayList<>();
    private List<UserAccount> users = new ArrayList<>();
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
        groups.clear();
        users = new ArrayList<>();
        commands = new ArrayList<>(defaultCommands());
        save();
    }

    public void unlock(char[] password) throws IOException {
        byte[] plain = vault.unlock(password);
        Document doc = Json.MAPPER.readValue(plain, Document.class);
        profiles.clear();
        groups.clear();
        if (doc.profiles != null) doc.profiles.stream().filter(Objects::nonNull).forEach(profiles::add);
        if (doc.groups != null) doc.groups.stream().filter(Objects::nonNull).forEach(groups::add);
        users = doc.users == null ? new ArrayList<>() : new ArrayList<>(doc.users);
        commands = doc.commands == null ? new ArrayList<>() : new ArrayList<>(doc.commands);
        if (doc.version < 2) {
            migrateVersion1();
            save();
        }
    }

    /** Version 1 grouped profiles by name and wrote every default out: create the groups, clear the defaults. */
    private void migrateVersion1() {
        Map<String, Profile> byName = new LinkedHashMap<>();
        for (Profile p : profiles) {
            Inheritance.clearVersion1Defaults(p);
            String name = p.group == null ? "" : p.group.trim();
            p.group = null;
            if (name.isEmpty()) continue;
            Profile g = byName.computeIfAbsent(name.toLowerCase(), k -> {
                Profile n = newGroup(name, null);
                groups.add(n);
                return n;
            });
            p.groupId = g.id;
        }
    }

    public void changePassword(char[] newPassword) throws IOException, GeneralSecurityException {
        vault.initialize(newPassword);
        save();
    }

    public synchronized void save() throws IOException {
        Document doc = new Document();
        doc.profiles = new ArrayList<>(profiles);
        doc.profiles.sort(Comparator.comparing((Profile p) -> p.name.toLowerCase()));
        doc.groups = new ArrayList<>(groups);
        doc.groups.sort(Comparator.comparing((Profile p) -> p.name.toLowerCase()));
        doc.users = new ArrayList<>(users);
        doc.commands = new ArrayList<>(commands);
        vault.write(Json.MAPPER.writeValueAsString(doc).getBytes(StandardCharsets.UTF_8));
    }

    // ================================================================================================================
    // Profiles

    public List<Profile> all() {
        return List.copyOf(profiles);
    }

    public Optional<Profile> find(String id) {
        if (id == null) return Optional.empty();
        return profiles.stream().filter(p -> p.id.equals(id)).findFirst();
    }

    /** Inserts or replaces (by id). */
    public void put(Profile profile) {
        replaceOrAdd(profiles, profile);
    }

    public void putAll(Collection<Profile> list) {
        list.forEach(this::put);
    }

    /** Removes the profile; profiles and groups using it as jump host connect without it. */
    public void remove(String id) {
        profiles.removeIf(p -> p.id.equals(id));
        for (Profile p : everything()) {
            if (id.equals(p.jumpProfileId)) p.jumpProfileId = null;
        }
    }

    /** Names of the profiles and groups that use this profile as their jump host. */
    public List<String> jumpHostUsers(String id) {
        return everything().stream().filter(p -> id.equals(p.jumpProfileId)).map(p -> p.name).toList();
    }

    // ================================================================================================================
    // Groups

    public static Profile newGroup(String name, String parentId) {
        Profile g = new Profile();
        g.name = name;
        g.groupId = parentId;
        return g;
    }

    public List<Profile> groups() {
        return List.copyOf(groups);
    }

    public Optional<Profile> findGroup(String id) {
        if (id == null) return Optional.empty();
        return groups.stream().filter(g -> g.id.equals(id)).findFirst();
    }

    public boolean isGroup(String id) {
        return findGroup(id).isPresent();
    }

    /** Inserts or replaces (by id). A parent that would create a cycle is replaced by the top level. */
    public void putGroup(Profile group) {
        if (group.groupId != null && (group.groupId.equals(group.id) || descendantGroupIds(group.id).contains(group.groupId))) {
            group.groupId = null;
        }
        replaceOrAdd(groups, group);
    }

    /** Removes the group; its profiles and sub-groups move to its parent. */
    public void removeGroup(String id) {
        Profile g = findGroup(id).orElse(null);
        if (g == null) return;
        for (Profile p : everything()) {
            if (id.equals(p.groupId)) p.groupId = g.groupId;
        }
        groups.remove(g);
    }

    /** Ids of the groups below this one, at any depth. */
    public Set<String> descendantGroupIds(String id) {
        Set<String> result = new HashSet<>();
        List<String> todo = new ArrayList<>(List.of(id));
        while (!todo.isEmpty()) {
            String cur = todo.remove(todo.size() - 1);
            for (Profile g : groups) {
                if (cur.equals(g.groupId) && result.add(g.id)) todo.add(g.id);
            }
        }
        return result;
    }

    /** The groups containing the node, outermost first. */
    public List<Profile> ancestors(Profile node) {
        List<Profile> chain = new ArrayList<>();
        Set<String> seen = new HashSet<>(Set.of(node.id));
        Profile cur = findGroup(node.groupId).orElse(null);
        while (cur != null && seen.add(cur.id)) {
            chain.add(cur);
            cur = findGroup(cur.groupId).orElse(null);
        }
        Collections.reverse(chain);
        return chain;
    }

    /** "Production / Web" for a group id, "" for the top level. */
    public String groupPath(String groupId) {
        Profile g = findGroup(groupId).orElse(null);
        if (g == null) return "";
        List<String> names = new ArrayList<>(ancestors(g).stream().map(p -> p.name).toList());
        names.add(g.name);
        return String.join(" / ", names);
    }

    // ================================================================================================================
    // Users

    public List<UserAccount> users() {
        return List.copyOf(users);
    }

    public Optional<UserAccount> findUser(String id) {
        if (id == null || id.isEmpty()) return Optional.empty();
        return users.stream().filter(u -> u.id.equals(id)).findFirst();
    }

    /** Replaces the saved users; profiles and groups using a removed user keep their own credentials only. */
    public void setUsers(List<UserAccount> list) {
        users = new ArrayList<>(list);
        Set<String> ids = new HashSet<>(users.stream().map(u -> u.id).toList());
        for (Profile p : everything()) {
            if (p.userId != null && !ids.contains(p.userId)) p.userId = null;
        }
    }

    /** Names of the profiles and groups that select this user. */
    public List<String> usersOf(String userId) {
        return everything().stream().filter(p -> userId.equals(p.userId)).map(p -> p.name).toList();
    }

    // ================================================================================================================
    // Inheritance

    /** The options the profile connects with: its own, then its groups', then the defaults. */
    public Profile resolve(Profile node) {
        Profile r = Inheritance.withDefaults(effective(node));
        List<Command> all = new ArrayList<>(inheritedCommands(node));
        all.addAll(node.commands == null ? List.of() : node.commands);
        r.commands = all;
        return r;
    }

    /** {@link #resolve(Profile)} by id, null when there is no such profile. Used to look up jump hosts. */
    public Profile resolved(String profileId) {
        return find(profileId).map(this::resolve).orElse(null);
    }

    /**
     * What the node would get if it set no option itself except its user: the values the editor shows for the
     * options left unset. Defaults are not applied.
     */
    public Profile inherited(Profile node) {
        Profile own = new Profile();
        own.userId = node.userId;
        own.terminalTheme = "";
        own = Inheritance.withUser(own, findUser(node.userId).orElse(null));
        Profile parent = findGroup(node.groupId).filter(g -> !g.id.equals(node.id))
                .map(g -> effective(g, new HashSet<>(Set.of(node.id)))).orElse(null);
        return Inheritance.merge(own, parent);
    }

    /** Commands of the node's groups, outermost first. */
    public List<Command> inheritedCommands(Profile node) {
        List<Command> list = new ArrayList<>();
        for (Profile g : ancestors(node)) {
            if (g.commands != null) list.addAll(g.commands);
        }
        return list;
    }

    private Profile effective(Profile node) {
        return effective(node, new HashSet<>());
    }

    private Profile effective(Profile node, Set<String> seen) {
        Profile own = Inheritance.withUser(node, findUser(node.userId).orElse(null));
        if (!seen.add(node.id)) return own;
        Profile parent = findGroup(node.groupId).map(g -> effective(g, seen)).orElse(null);
        return Inheritance.merge(own, parent);
    }

    // ================================================================================================================
    // Commands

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

    // ================================================================================================================

    private List<Profile> everything() {
        List<Profile> all = new ArrayList<>(profiles);
        all.addAll(groups);
        return all;
    }

    private static void replaceOrAdd(List<Profile> list, Profile item) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id.equals(item.id)) {
                list.set(i, item);
                return;
            }
        }
        list.add(item);
    }
}
