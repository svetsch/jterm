package jterm.term;

import com.jcraft.jsch.AgentIdentityRepository;
import com.jcraft.jsch.Channel;
import com.jcraft.jsch.ChannelExec;
import com.jcraft.jsch.ChannelShell;
import com.jcraft.jsch.HostKey;
import com.jcraft.jsch.HostKeyRepository;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.PageantConnector;
import com.jcraft.jsch.Proxy;
import com.jcraft.jsch.ProxyHTTP;
import com.jcraft.jsch.ProxySOCKS4;
import com.jcraft.jsch.ProxySOCKS5;
import com.jcraft.jsch.Session;
import com.jcraft.jsch.SocketFactory;
import com.jcraft.jsch.UIKeyboardInteractive;
import com.jcraft.jsch.UserInfo;
import jterm.model.Profile;
import jterm.model.Profile.ProxyType;
import jterm.model.Profile.Toggle;
import jterm.model.Tunnel;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.function.Function;

/** Built-in SSH-2 client (JSch): password, public key (.ppk / OpenSSH), Pageant, keyboard-interactive, GSSAPI. */
public class SshConnector extends Connector {

    private static final int TIMEOUT_MS = 20_000;

    private final Path knownHosts;
    private final Function<String, Profile> profileLookup;
    private final List<Session> sessions = new ArrayList<>(); // jump hosts first, target last
    private Channel channel;
    private final CountDownLatch noShellClosed = new CountDownLatch(1);

    public SshConnector(Profile profile, FxPrompts prompts, Path knownHosts, Function<String, Profile> profileLookup) {
        super(profile, prompts);
        this.knownHosts = knownHosts;
        this.profileLookup = profileLookup;
    }

    @Override
    public void open() throws Exception {
        Session session = connectSession(profile, new LinkedHashSet<>());
        startTunnels(session);

        if (profile.noShell) {
            notice("Connected without a shell (-N). Port forwardings stay active until this tab is closed.");
            setStreams(new BlockingEmptyStream(noShellClosed), OutputStream.nullOutputStream());
            return;
        }
        String command = profile.remoteCommand == null ? "" : profile.remoteCommand.strip();
        Channel ch;
        if (!command.isEmpty()) {
            ChannelExec exec = (ChannelExec) session.openChannel("exec");
            exec.setCommand(command);
            exec.setPty(profile.pty != Toggle.OFF);
            exec.setPtyType(terminalType(), columns, rows, 0, 0);
            exec.setAgentForwarding(profile.agentForwarding == Toggle.ON);
            exec.setXForwarding(profile.x11Forwarding == Toggle.ON);
            ch = exec;
        } else {
            ChannelShell shell = (ChannelShell) session.openChannel("shell");
            shell.setPty(profile.pty != Toggle.OFF);
            shell.setPtyType(terminalType(), columns, rows, 0, 0);
            shell.setAgentForwarding(profile.agentForwarding == Toggle.ON);
            shell.setXForwarding(profile.x11Forwarding == Toggle.ON);
            ch = shell;
        }
        InputStream input = ch.getInputStream();
        OutputStream output = ch.getOutputStream();
        ch.connect(TIMEOUT_MS);
        channel = ch;
        setStreams(input, output);
    }

    /** The authenticated session to the target host once {@link #open()} succeeded (for SFTP / scp), else null. */
    public Session session() {
        return sessions.isEmpty() ? null : sessions.get(sessions.size() - 1);
    }

    private String terminalType() {
        return profile.terminalType == null || profile.terminalType.isBlank() ? "xterm-256color" : profile.terminalType;
    }

    /** Opens an authenticated session for the profile, through its jump hosts / proxy. */
    private Session connectSession(Profile p, Set<String> visiting) throws Exception {
        if (!visiting.add(p.id)) throw new JSchException("Jump host loop at profile '" + p.name + "'");
        if (p.host == null || p.host.isBlank()) throw new JSchException("Profile '" + p.name + "' has no host name");

        JSch jsch = new JSch();
        if (!Files.exists(knownHosts)) Files.createFile(knownHosts);
        jsch.setKnownHosts(knownHosts.toString());

        boolean hasKey = p.privateKeyFile != null && !p.privateKeyFile.isBlank();
        if (hasKey) {
            jsch.addIdentity(p.privateKeyFile.trim());
        } else if (p.agentAuth != Toggle.OFF) {
            try {
                PageantConnector pageant = new PageantConnector();
                if (pageant.isAvailable()) jsch.setIdentityRepository(new AgentIdentityRepository(pageant));
            } catch (Exception | LinkageError e) {
                // Pageant not running
            }
        }
        if (p.certificateFile != null && !p.certificateFile.isBlank()) {
            notice("Detached certificates (-cert) are only supported in PuTTY mode; the plain key is used.");
        }

        String host = p.host.trim();
        String connectHost = resolve(host, p.addressFamily);
        int port = p.port != null ? p.port : 22;
        String user = p.username == null || p.username.isBlank() ? askUser(p) : p.username.trim();
        Session s = jsch.getSession(user, connectHost, port);
        if (!connectHost.equals(host)) s.setHostKeyAlias(host);
        if (p.logicalHost != null && !p.logicalHost.isBlank()) s.setHostKeyAlias(p.logicalHost.trim());
        s.setHostKeyRepository(new PinnedHostKeys(jsch.getHostKeyRepository(), jsch, p.hostKeys));
        s.setUserInfo(new Auth(p));
        s.setConfig("StrictHostKeyChecking", "ask");
        s.setConfig("PreferredAuthentications", authMethods(p, hasKey));
        if (p.compression == Toggle.ON) {
            s.setConfig("compression.s2c", "zlib@openssh.com,zlib,none");
            s.setConfig("compression.c2s", "zlib@openssh.com,zlib,none");
        }
        int keepAlive = p.effectiveKeepAlive();
        if (keepAlive > 0) {
            s.setServerAliveInterval(keepAlive * 1000);
            // like OpenSSH: give up after 3 unanswered keep-alives, not after the first one (JSch's default), so a
            // short network stall does not close the session
            s.setServerAliveCountMax(3);
        }
        if (p.x11Forwarding == Toggle.ON) {
            s.setX11Host("127.0.0.1");
            s.setX11Port(6000);
        }
        Proxy proxy = proxyFor(p, visiting);
        if (proxy != null) s.setProxy(proxy);
        if (p.sshVersion == Profile.SshVersion.V1) notice("SSH-1 is not supported by the built-in client; using SSH-2.");

        s.connect(TIMEOUT_MS);
        sessions.add(s);
        return s;
    }

    private Proxy proxyFor(Profile p, Set<String> visiting) throws Exception {
        ProxyType type = p.proxyType;
        String ph = p.proxyHost == null ? "" : p.proxyHost.trim();
        switch (type) {
            case HTTP -> {
                ProxyHTTP proxy = new ProxyHTTP(ph, p.proxyPort != null ? p.proxyPort : 80);
                if (!p.proxyUsername.isBlank()) proxy.setUserPasswd(p.proxyUsername, nz(p.proxyPassword));
                return proxy;
            }
            case SOCKS4 -> {
                ProxySOCKS4 proxy = new ProxySOCKS4(ph, p.proxyPort != null ? p.proxyPort : 1080);
                if (!p.proxyUsername.isBlank()) proxy.setUserPasswd(p.proxyUsername, nz(p.proxyPassword));
                return proxy;
            }
            case SOCKS5 -> {
                ProxySOCKS5 proxy = new ProxySOCKS5(ph, p.proxyPort != null ? p.proxyPort : 1080);
                if (!p.proxyUsername.isBlank()) proxy.setUserPasswd(p.proxyUsername, nz(p.proxyPassword));
                return proxy;
            }
            case LOCAL -> {
                return new CommandProxy(p);
            }
            case SSH_TCPIP -> {
                Profile jump = p.jumpProfileId == null ? null : profileLookup.apply(p.jumpProfileId);
                if (jump == null) {
                    // plain jump host name: same user, default port
                    jump = new Profile();
                    jump.id = "jump:" + ph;
                    jump.name = ph;
                    jump.host = ph;
                    jump.port = p.proxyPort;
                    jump.username = p.proxyUsername.isBlank() ? p.username : p.proxyUsername;
                    jump.password = p.proxyPassword;
                    jump.privateKeyFile = p.privateKeyFile;
                }
                return new JumpProxy(connectSession(jump, visiting));
            }
            case TELNET, SSH_EXEC, SSH_SUBSYSTEM -> {
                notice("Proxy type '" + type.label + "' is only supported in PuTTY mode; connecting directly.");
                return null;
            }
            default -> {
                return null;
            }
        }
    }

    private static String authMethods(Profile p, boolean hasKey) {
        List<String> methods = new ArrayList<>();
        if (p.gssapiAuth == Toggle.ON) methods.add("gssapi-with-mic");
        if (hasKey || p.agentAuth != Toggle.OFF) methods.add("publickey");
        if (p.keyboardInteractive != Toggle.OFF) methods.add("keyboard-interactive");
        methods.add("password");
        return String.join(",", methods);
    }

    private static String resolve(String host, Profile.AddressFamily family) {
        if (family == Profile.AddressFamily.DEFAULT) return host;
        try {
            for (InetAddress a : InetAddress.getAllByName(host)) {
                if (family == Profile.AddressFamily.IPV4 && a instanceof Inet4Address) return a.getHostAddress();
                if (family == Profile.AddressFamily.IPV6 && a instanceof Inet6Address) return a.getHostAddress();
            }
        } catch (IOException ignored) {
            // let JSch report the error
        }
        return host;
    }

    private String askUser(Profile p) throws JSchException {
        String[] r = prompts.fields("Login to " + p.host, new String[]{"User name:"}, new boolean[]{true});
        if (r == null || r[0].isBlank()) throw new JSchException("Login cancelled");
        return r[0].trim();
    }

    private void startTunnels(Session s) throws JSchException {
        for (Tunnel t : profile.tunnels) {
            String bind = t.listenAddress == null || t.listenAddress.isBlank() ? null : t.listenAddress.trim();
            switch (t.type) {
                case LOCAL -> s.setPortForwardingL(bind == null ? "127.0.0.1" : bind, t.listenPort,
                        t.destinationHost, t.destinationPort);
                case REMOTE -> s.setPortForwardingR(bind, t.listenPort, t.destinationHost, t.destinationPort);
                case DYNAMIC -> notice("Dynamic (SOCKS) forwarding on port " + t.listenPort
                        + " is only supported in PuTTY mode.");
            }
        }
        if (!profile.tunnels.isEmpty()) {
            notice("Port forwardings: " + String.join(", ", profile.tunnels.stream()
                    .filter(t -> t.type != Tunnel.Type.DYNAMIC).map(Tunnel::toString).toList()));
        }
    }

    @Override
    protected void onResize(int columns, int rows) {
        if (channel instanceof ChannelShell shell) shell.setPtySize(columns, rows, 0, 0);
        else if (channel instanceof ChannelExec exec) exec.setPtySize(columns, rows, 0, 0);
    }

    @Override
    protected void doClose() {
        noShellClosed.countDown();
        if (channel != null) channel.disconnect();
        for (int i = sessions.size() - 1; i >= 0; i--) sessions.get(i).disconnect();
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    // ================================================================================================================

    /** Answers JSch's authentication questions: stored secrets first, then dialogs. */
    private class Auth implements UserInfo, UIKeyboardInteractive {
        private final Profile p;
        private boolean storedPasswordUsed;
        private boolean storedKiUsed;
        private String password;
        private String passphrase;

        Auth(Profile p) {
            this.p = p;
        }

        @Override
        public String getPassphrase() {
            return passphrase;
        }

        @Override
        public String getPassword() {
            return password;
        }

        @Override
        public boolean promptPassword(String message) {
            if (!storedPasswordUsed && p.password != null && !p.password.isEmpty()) {
                storedPasswordUsed = true;
                password = p.password;
                return true;
            }
            password = prompts.secret(message);
            return password != null;
        }

        @Override
        public boolean promptPassphrase(String message) {
            passphrase = prompts.secret(message);
            return passphrase != null;
        }

        @Override
        public boolean promptYesNo(String message) {
            return prompts.yesNo(message);
        }

        @Override
        public void showMessage(String message) {
            notice(message.strip());
        }

        @Override
        public String[] promptKeyboardInteractive(String destination, String name, String instruction,
                                                  String[] prompt, boolean[] echo) {
            if (!storedKiUsed && prompt.length == 1 && !echo[0] && p.password != null && !p.password.isEmpty()
                    && prompt[0].toLowerCase(Locale.ROOT).contains("password")) {
                storedKiUsed = true;
                return new String[]{p.password};
            }
            if (prompt.length == 0) return new String[0];
            String header = (name == null || name.isBlank() ? destination : name)
                    + (instruction == null || instruction.isBlank() ? "" : "\n" + instruction);
            return prompts.fields(header, prompt, echo);
        }
    }

    /** Accepts host keys whose fingerprint is listed in the profile (like PuTTY's -hostkey). */
    private record PinnedHostKeys(HostKeyRepository delegate, JSch jsch, List<String> pinned)
            implements HostKeyRepository {

        @Override
        public int check(String host, byte[] key) {
            if (pinned != null && !pinned.isEmpty()) {
                try {
                    String fp = normalize(new HostKey(host, key).getFingerPrint(jsch));
                    for (String pin : pinned) {
                        if (!pin.isBlank() && normalize(pin).equalsIgnoreCase(fp)) return OK;
                    }
                } catch (JSchException ignored) {
                    // fall back to known_hosts
                }
            }
            return delegate.check(host, key);
        }

        /** "ssh-ed25519 255 SHA256:abc=" → "SHA256:abc" */
        private static String normalize(String fp) {
            String[] parts = fp.trim().split("\\s+");
            String last = parts[parts.length - 1];
            while (last.endsWith("=")) last = last.substring(0, last.length() - 1);
            return last;
        }

        @Override
        public void add(HostKey hostkey, UserInfo ui) {
            delegate.add(hostkey, ui);
        }

        @Override
        public void remove(String host, String type) {
            delegate.remove(host, type);
        }

        @Override
        public void remove(String host, String type, byte[] key) {
            delegate.remove(host, type, key);
        }

        @Override
        public String getKnownHostsRepositoryID() {
            return delegate.getKnownHostsRepositoryID();
        }

        @Override
        public HostKey[] getHostKey() {
            return delegate.getHostKey();
        }

        @Override
        public HostKey[] getHostKey(String host, String type) {
            return delegate.getHostKey(host, type);
        }
    }

    /** Tunnels the connection through an SSH jump host (direct-tcpip channel). */
    private static class JumpProxy implements Proxy {
        private final Session jump;
        private Channel channel;
        private InputStream in;
        private OutputStream out;

        JumpProxy(Session jump) {
            this.jump = jump;
        }

        @Override
        public void connect(SocketFactory factory, String host, int port, int timeout) throws Exception {
            channel = jump.getStreamForwarder(host, port);
            in = channel.getInputStream();
            out = channel.getOutputStream();
            channel.connect(timeout);
        }

        @Override
        public InputStream getInputStream() {
            return in;
        }

        @Override
        public OutputStream getOutputStream() {
            return out;
        }

        @Override
        public Socket getSocket() {
            return null;
        }

        @Override
        public void close() {
            if (channel != null) channel.disconnect();
        }
    }

    /** Local proxy command (PuTTY's "Local" proxy type): the connection runs over the command's stdin/stdout. */
    private static class CommandProxy implements Proxy {
        private final Profile p;
        private Process process;

        CommandProxy(Profile p) {
            this.p = p;
        }

        @Override
        public void connect(SocketFactory factory, String host, int port, int timeout) throws Exception {
            String cmd = nz(p.proxyCommand)
                    .replace("%host", host).replace("%port", String.valueOf(port))
                    .replace("%user", nz(p.proxyUsername)).replace("%pass", nz(p.proxyPassword))
                    .replace("%proxyhost", nz(p.proxyHost))
                    .replace("%proxyport", p.proxyPort == null ? "" : String.valueOf(p.proxyPort))
                    .replace("\\\\", "\\");
            process = new ProcessBuilder("cmd.exe", "/c", cmd).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        }

        @Override
        public InputStream getInputStream() {
            return process.getInputStream();
        }

        @Override
        public OutputStream getOutputStream() {
            return process.getOutputStream();
        }

        @Override
        public Socket getSocket() {
            return null;
        }

        @Override
        public void close() {
            if (process != null) process.destroy();
        }
    }

    /** Input that stays open (no data) until the connection is closed. */
    private static class BlockingEmptyStream extends InputStream {
        private final CountDownLatch closed;

        BlockingEmptyStream(CountDownLatch closed) {
            this.closed = closed;
        }

        @Override
        public int read() throws IOException {
            try {
                closed.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return -1;
        }
    }
}
