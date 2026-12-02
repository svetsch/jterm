package jterm.files;

import com.jcraft.jsch.JSch;
import com.jcraft.jsch.Session;
import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory;
import org.apache.sshd.scp.server.ScpCommandFactory;
import org.apache.sshd.server.Environment;
import org.apache.sshd.server.ExitCallback;
import org.apache.sshd.server.SshServer;
import org.apache.sshd.server.channel.ChannelSession;
import org.apache.sshd.server.command.Command;
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider;
import org.apache.sshd.sftp.server.SftpSubsystemFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

/**
 * An in-process SSH server for tests: user "test", password "secret", files under a root folder. With SFTP, or with
 * scp only (plus a "pwd" command, like a server without the SFTP subsystem). Its shell prints a prompt and
 * swallows what it receives.
 */
public final class TestSshServer implements AutoCloseable {

    public static final String USER = "test";
    public static final String PASSWORD = "secret";

    private final SshServer server;

    public TestSshServer(Path root, Path hostKey, boolean sftp) throws IOException {
        server = SshServer.setUpDefaultServer();
        server.setHost("127.0.0.1");
        server.setPort(0);
        server.setKeyPairProvider(new SimpleGeneratorHostKeyProvider(hostKey));
        server.setPasswordAuthenticator((u, p, s) -> USER.equals(u) && PASSWORD.equals(p));
        server.setFileSystemFactory(new VirtualFileSystemFactory(root));
        if (sftp) server.setSubsystemFactories(List.of(new SftpSubsystemFactory()));
        server.setCommandFactory(new ScpCommandFactory.Builder()
                .withDelegate((channel, command) -> new Fixed(command.strip().equals("pwd") ? "/\n" : null))
                .build());
        server.setShellFactory(channel -> new Fixed("$ "));
        server.start();
    }

    public int port() {
        return server.getPort();
    }

    /** A connected JSch session, like the one of a terminal tab. */
    public Session connect() throws Exception {
        Session s = new JSch().getSession(USER, "127.0.0.1", port());
        s.setPassword(PASSWORD);
        s.setConfig("StrictHostKeyChecking", "no");
        s.connect(10_000);
        return s;
    }

    @Override
    public void close() throws IOException {
        server.stop(true);
    }

    /** Prints a fixed text and exits (commands), or prints it and keeps reading (shell, text "$ "). */
    private static final class Fixed implements Command {
        private final String text;
        private InputStream in;
        private OutputStream out;
        private OutputStream err;
        private ExitCallback exit;

        Fixed(String text) {
            this.text = text;
        }

        @Override
        public void setInputStream(InputStream in) {
            this.in = in;
        }

        @Override
        public void setOutputStream(OutputStream out) {
            this.out = out;
        }

        @Override
        public void setErrorStream(OutputStream err) {
            this.err = err;
        }

        @Override
        public void setExitCallback(ExitCallback callback) {
            this.exit = callback;
        }

        @Override
        public void start(ChannelSession channel, Environment env) {
            Thread t = new Thread(() -> {
                try {
                    if (text == null) {
                        err.write("command not supported\n".getBytes(StandardCharsets.UTF_8));
                        err.flush();
                        exit.onExit(127);
                        return;
                    }
                    out.write(text.getBytes(StandardCharsets.UTF_8));
                    out.flush();
                    if (text.equals("$ ")) {
                        while (in.read() >= 0) {
                            // shell: swallow the input
                        }
                    }
                    exit.onExit(0);
                } catch (IOException e) {
                    exit.onExit(1);
                }
            });
            t.setDaemon(true);
            t.start();
        }

        @Override
        public void destroy(ChannelSession channel) {
        }
    }
}
