package jterm.store;

import jterm.model.Command;
import jterm.model.Profile;
import jterm.model.Profile.Toggle;
import jterm.model.UserAccount;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InheritanceTest {

    private static ProfileStore store(Path dir) throws Exception {
        ProfileStore s = new ProfileStore(new Vault(dir.resolve("profiles.vault")));
        s.create("a test password".toCharArray());
        return s;
    }

    @Test
    void profilesInheritFromNestedGroupsAndOverride(@TempDir Path dir) throws Exception {
        ProfileStore s = store(dir);
        Profile prod = ProfileStore.newGroup("Production", null);
        prod.username = "admin";
        prod.port = 2222;
        prod.compression = Toggle.ON;
        prod.proxyType = Profile.ProxyType.SOCKS5;
        prod.proxyHost = "socks.example.com";
        prod.keepAliveSeconds = 60;
        prod.verbose = true;
        s.putGroup(prod);
        Profile web = ProfileStore.newGroup("Web", prod.id);
        web.port = 2200;
        s.putGroup(web);
        Profile p = new Profile();
        p.name = "web-1";
        p.host = "web-1.example.com";
        p.compression = Toggle.OFF;
        p.verbose = false;
        p.groupId = web.id;
        s.put(p);

        Profile r = s.resolve(p);
        assertEquals("web-1", r.name);
        assertEquals("web-1.example.com", r.host);
        assertEquals("admin", r.username, "from the outer group");
        assertEquals(2200, r.port, "the inner group overrides the outer one");
        assertEquals(Toggle.OFF, r.compression, "the profile overrides its groups");
        assertEquals(Profile.ProxyType.SOCKS5, r.proxyType);
        assertEquals("socks.example.com", r.proxyHost);
        assertEquals(60, r.keepAliveSeconds);
        assertFalse(r.verbose, "an explicit No overrides an inherited Yes");
        assertEquals(Profile.Protocol.SSH, r.protocol, "defaults fill what nobody sets");
        assertEquals(Profile.DEFAULT_TERMINAL_TYPE, r.terminalType);
        assertEquals("Production / Web", s.groupPath(web.id));

        Profile hints = s.inherited(p);
        assertEquals(2200, hints.port, "the editor shows what the profile would inherit");
        assertEquals(Toggle.ON, hints.compression);
        assertTrue(Inheritance.isUnset(hints.host), "nothing inherited for the host");
    }

    @Test
    void aSelectedUserSuppliesAllCredentials(@TempDir Path dir) throws Exception {
        ProfileStore s = store(dir);
        UserAccount deploy = new UserAccount();
        deploy.name = "deploy";
        deploy.username = "deploy";
        deploy.password = "deploy-pw";
        UserAccount admin = new UserAccount();
        admin.name = "admin";
        admin.username = "root";
        admin.password = "root-pw";
        admin.sudoPassword = "root-sudo";
        s.setUsers(List.of(deploy, admin));

        Profile group = ProfileStore.newGroup("Servers", null);
        group.userId = admin.id;
        s.putGroup(group);

        Profile inherits = new Profile();
        inherits.groupId = group.id;
        inherits.host = "a";
        Profile r = s.resolve(inherits);
        assertEquals("root", r.username);
        assertEquals("root-pw", r.password);
        assertEquals("root-sudo", r.effectiveSudoPassword());

        Profile other = new Profile();
        other.groupId = group.id;
        other.host = "b";
        other.userId = deploy.id;
        r = s.resolve(other);
        assertEquals("deploy", r.username);
        assertEquals("deploy-pw", r.password);
        assertNull(r.sudoPassword, "the group user's sudo password must not leak into another user");
        assertEquals("deploy-pw", r.effectiveSudoPassword());

        other.sudoPassword = "own-sudo";
        assertEquals("own-sudo", s.resolve(other).effectiveSudoPassword(), "the profile's own value wins");

        assertEquals(List.of("Servers"), s.usersOf(admin.id));
        s.setUsers(List.of(deploy));
        assertNull(group.userId, "removing a user clears the references to it");
    }

    @Test
    void commandsAddUp(@TempDir Path dir) throws Exception {
        ProfileStore s = store(dir);
        Profile outer = ProfileStore.newGroup("Outer", null);
        outer.commands.add(new Command("outer", "uptime", false));
        s.putGroup(outer);
        Profile inner = ProfileStore.newGroup("Inner", outer.id);
        inner.commands.add(new Command("inner", "df -h", false));
        s.putGroup(inner);
        Profile p = new Profile();
        p.groupId = inner.id;
        p.commands.add(new Command("own", "ls", false));
        assertEquals(List.of("outer", "inner", "own"), s.resolve(p).commands.stream().map(c -> c.name).toList());
    }

    @Test
    void groupsCannotFormCyclesAndDeletionMovesChildrenUp(@TempDir Path dir) throws Exception {
        ProfileStore s = store(dir);
        Profile a = ProfileStore.newGroup("A", null);
        s.putGroup(a);
        Profile b = ProfileStore.newGroup("B", a.id);
        s.putGroup(b);
        a.groupId = b.id;
        s.putGroup(a);
        assertNull(a.groupId, "a group cannot be moved into its own sub-group");

        Profile p = new Profile();
        p.groupId = b.id;
        s.put(p);
        s.removeGroup(b.id);
        assertEquals(a.id, p.groupId);
        assertFalse(s.isGroup(b.id));
    }

    @Test
    void version1VaultsAreMigrated(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("profiles.vault");
        Vault v = new Vault(file);
        v.initialize("old password".toCharArray());
        String v1 = """
                {"version":1,"profiles":[
                  {"id":"p1","name":"web","group":"Prod","protocol":"SSH","host":"web","serialLine":"COM1",
                   "serialSpeed":9600,"serialDataBits":8,"terminalType":"xterm-256color","charset":"UTF-8",
                   "keepAliveSeconds":30,"noShell":false,"verbose":false,"restrictAcl":true},
                  {"id":"p2","name":"db","group":"prod","protocol":"TELNET","host":"db","keepAliveSeconds":10},
                  {"id":"p3","name":"lab","group":"","host":"lab"}],
                 "commands":[]}""";
        v.write(v1.getBytes(StandardCharsets.UTF_8));

        ProfileStore s = new ProfileStore(new Vault(file));
        s.unlock("old password".toCharArray());
        assertEquals(1, s.groups().size(), "groups are created from the names, ignoring case");
        Profile web = s.find("p1").orElseThrow();
        Profile db = s.find("p2").orElseThrow();
        assertEquals(s.groups().get(0).id, web.groupId);
        assertEquals(web.groupId, db.groupId);
        assertNull(s.find("p3").orElseThrow().groupId);
        assertNull(web.group);
        assertNull(web.protocol, "old defaults become inheritable");
        assertNull(web.keepAliveSeconds);
        assertNull(web.verbose);
        assertTrue(web.restrictAcl, "explicit values are kept");
        assertEquals(Profile.Protocol.TELNET, db.protocol);
        assertEquals(10, db.keepAliveSeconds);
        assertEquals(30, s.resolve(web).effectiveKeepAlive());

        ProfileStore again = new ProfileStore(new Vault(file));
        again.unlock("old password".toCharArray());
        assertEquals(s.groups().get(0).id, again.groups().get(0).id, "the migration is saved once");
    }
}
