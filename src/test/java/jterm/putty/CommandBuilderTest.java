package jterm.putty;

import jterm.model.Profile;
import jterm.model.Profile.Protocol;
import jterm.model.Profile.Toggle;
import jterm.model.Tunnel;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommandBuilderTest {

    private static List<String> build(Profile p, String load, String pw, String cmd) {
        return CommandBuilder.build(p, new CommandBuilder.Inputs("putty.exe", load, pw, cmd));
    }

    @Test
    void sshWithKeyAgentTunnelsAndPasswordFile() {
        Profile p = new Profile();
        p.host = "server.example.com";
        p.port = 2222;
        p.username = "bob";
        p.privateKeyFile = "C:\\keys\\bob.ppk";
        p.agentAuth = Toggle.OFF;
        p.agentForwarding = Toggle.ON;
        p.compression = Toggle.ON;
        p.sshVersion = Profile.SshVersion.V2;
        p.tunnels.add(new Tunnel(Tunnel.Type.LOCAL, "", 8080, "localhost", 80));
        p.tunnels.add(new Tunnel(Tunnel.Type.DYNAMIC, "127.0.0.1", 1080, "", 0));
        p.hostKeys = List.of("SHA256:abc");

        List<String> args = build(p, null, "C:\\tmp\\pw.txt", null);
        assertEquals(List.of("putty.exe", "-ssh", "-P", "2222", "-l", "bob",
                "-pwfile", "C:\\tmp\\pw.txt", "-i", "C:\\keys\\bob.ppk", "-noagent", "-2", "-C", "-A",
                "-L", "8080:localhost:80", "-D", "127.0.0.1:1080", "-hostkey", "SHA256:abc",
                "server.example.com"), args);
    }

    @Test
    void loadComesFirstAndBareBaseSessionOnlyLoads() {
        Profile p = new Profile();
        p.baseSession = "my session";
        assertEquals(List.of("putty.exe", "-load", "my session"), build(p, "my session", null, null));
    }

    @Test
    void serialUsesLineAndSercfg() {
        Profile p = new Profile();
        p.protocol = Protocol.SERIAL;
        p.serialLine = "COM3";
        p.serialSpeed = 115200;
        p.serialFlowControl = Profile.FlowControl.NONE;
        assertEquals(List.of("putty.exe", "-serial", "-sercfg", "115200,8,n,1,N", "COM3"), build(p, null, null, null));
    }

    @Test
    void passwordIgnoredForTelnet() {
        Profile p = new Profile();
        p.protocol = Protocol.TELNET;
        p.host = "router";
        List<String> args = build(p, null, "pw.txt", null);
        assertFalse(args.contains("-pwfile"));
        assertEquals(List.of("putty.exe", "-telnet", "router"), args);
    }

    @Test
    void extraArgsSplitWithQuotes() {
        assertEquals(List.of("-a", "b c", "d"), CommandBuilder.splitArgs("-a \"b c\"  d"));
        assertEquals("putty.exe -load \"x y\"", CommandBuilder.toDisplayString(List.of("putty.exe", "-load", "x y")));
    }

    @Test
    void registryOnlySettingsNeedGeneratedSession() {
        Profile p = new Profile();
        p.host = "h";
        assertTrue(SessionMapper.registryOnlyValues(p, "", "").isEmpty());
        p.gssapiAuth = Toggle.OFF;
        p.proxyType = Profile.ProxyType.SSH_TCPIP;
        Map<String, Object> v = SessionMapper.registryOnlyValues(p, "jump", "");
        assertEquals(0, v.get("AuthGSSAPI"));
        assertEquals(6, v.get("ProxyMethod"));
        assertEquals("jump", v.get("ProxyHost"));
        assertEquals(22, v.get("ProxyPort"));
    }

    @Test
    void portForwardingsRegistryFormat() {
        List<Tunnel> t = List.of(new Tunnel(Tunnel.Type.LOCAL, "", 8080, "web", 80),
                new Tunnel(Tunnel.Type.DYNAMIC, "", 1080, "", 0));
        assertEquals("L8080=web:80,D1080=", SessionMapper.portForwardings(t));
    }

    @Test
    void sessionNameEscaping() {
        assertEquals("tapcore%20(tailscale)", SessionStore.escape("tapcore (tailscale)"));
        assertEquals("%2Ehidden.x", SessionStore.escape(".hidden.x"));
        assertEquals("ws_vm_oracle (cloudflare)", SessionStore.unescape("ws_vm_oracle%20(cloudflare)"));
        assertEquals("a%b", SessionStore.unescape(SessionStore.escape("a%b")));
    }
}
