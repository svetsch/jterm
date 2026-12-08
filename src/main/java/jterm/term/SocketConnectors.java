package jterm.term;

import com.fazecast.jSerialComm.SerialPort;
import jterm.model.Profile;
import jterm.model.Profile.ProxyType;
import org.apache.commons.net.bsd.RLoginClient;
import org.apache.commons.net.telnet.EchoOptionHandler;
import org.apache.commons.net.telnet.SuppressGAOptionHandler;
import org.apache.commons.net.telnet.TelnetCommand;
import org.apache.commons.net.telnet.TelnetClient;
import org.apache.commons.net.telnet.TerminalTypeOptionHandler;
import org.apache.commons.net.telnet.WindowSizeOptionHandler;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.Duration;
import java.util.regex.Pattern;

/** Built-in Telnet, Rlogin, Raw and Serial clients. */
public final class SocketConnectors {

    private static final int TIMEOUT_MS = 20_000;
    private static final Pattern LOGIN_PROMPT = Pattern.compile("(?i)(login|user ?name)[^\\r\\n:]*:\\s*$");
    private static final Pattern PASSWORD_PROMPT = Pattern.compile("(?i)password[^\\r\\n:]*:\\s*$");

    private SocketConnectors() {
    }

    static String host(Profile p) {
        return p.host == null ? "" : p.host.trim();
    }

    static int port(Profile p) {
        return p.port != null ? p.port : p.protocol.defaultPort;
    }

    /** SOCKS proxies are supported for socket protocols; other proxy types need PuTTY mode. */
    static java.net.Proxy socketProxy(Profile p, Connector c) {
        if (p.proxyType == ProxyType.SOCKS4 || p.proxyType == ProxyType.SOCKS5) {
            int port = p.proxyPort != null ? p.proxyPort : 1080;
            return new java.net.Proxy(java.net.Proxy.Type.SOCKS, InetSocketAddress.createUnresolved(p.proxyHost.trim(), port));
        }
        if (p.proxyType != ProxyType.INHERIT && p.proxyType != ProxyType.NONE) {
            c.notice("Proxy type '" + p.proxyType.label + "' is only supported in PuTTY mode for "
                    + p.protocol.label + "; connecting directly.");
        }
        return null;
    }

    // ================================================================================================================

    public static class Telnet extends Connector {
        private TelnetClient client;

        public Telnet(Profile profile, FxPrompts prompts) {
            super(profile, prompts);
        }

        @Override
        public void open() throws Exception {
            String term = profile.terminalType == null || profile.terminalType.isBlank() ? "xterm" : profile.terminalType;
            client = new TelnetClient(term);
            client.addOptionHandler(new TerminalTypeOptionHandler(term, false, false, true, false));
            client.addOptionHandler(new EchoOptionHandler(false, false, true, false));
            client.addOptionHandler(new SuppressGAOptionHandler(true, true, true, true));
            client.addOptionHandler(new WindowSizeOptionHandler(columns, rows, true, false, true, false));
            java.net.Proxy proxy = socketProxy(profile, this);
            if (proxy != null) client.setProxy(proxy);
            client.setConnectTimeout(TIMEOUT_MS);
            client.connect(host(profile), port(profile));
            // Telnet has no authentication protocol: type the stored credentials at the login prompts.
            if (profile.username != null && !profile.username.isBlank()) {
                prompts().expect(LOGIN_PROMPT, profile.username.trim() + "\r", Duration.ofSeconds(30), null);
            }
            if (profile.password != null && !profile.password.isEmpty()) {
                prompts().expect(PASSWORD_PROMPT, profile.password + "\r", Duration.ofSeconds(30), null);
            }
            setStreams(client.getInputStream(), client.getOutputStream());
        }

        @Override
        protected boolean hasKeepAlivePacket() {
            return true;
        }

        /** Telnet NOP (IAC NOP), which servers ignore, like PuTTY's Telnet keep-alives. */
        @Override
        protected void sendKeepAlive() throws IOException {
            synchronized (writeLock) {
                client.sendCommand((byte) TelnetCommand.NOP);
            }
        }

        @Override
        protected void doClose() {
            try {
                if (client != null) client.disconnect();
            } catch (IOException ignored) {
                // closing anyway
            }
        }
    }

    // ================================================================================================================

    public static class Rlogin extends Connector {
        private RLoginClient client;

        public Rlogin(Profile profile, FxPrompts prompts) {
            super(profile, prompts);
        }

        @Override
        public void open() throws Exception {
            client = new RLoginClient();
            java.net.Proxy proxy = socketProxy(profile, this);
            if (proxy != null) client.setProxy(proxy);
            client.setConnectTimeout(TIMEOUT_MS);
            client.connect(host(profile), port(profile));
            String local = System.getProperty("user.name", "user");
            String remote = profile.username == null || profile.username.isBlank() ? local : profile.username.trim();
            String term = profile.terminalType == null || profile.terminalType.isBlank() ? "xterm" : profile.terminalType;
            // Rlogin has no keep-alive message: TCP keep-alive at least lets the system probe the connection
            if (profile.effectiveKeepAlive() > 0) client.setKeepAlive(true);
            client.rlogin(local, remote, term + "/38400");
            if (profile.password != null && !profile.password.isEmpty()) {
                prompts().expect(PASSWORD_PROMPT, profile.password + "\r", Duration.ofSeconds(30), null);
            }
            setStreams(client.getInputStream(), client.getOutputStream());
        }

        @Override
        protected void doClose() {
            try {
                if (client != null) client.disconnect();
            } catch (IOException ignored) {
                // closing anyway
            }
        }
    }

    // ================================================================================================================

    public static class Raw extends Connector {
        private Socket socket;

        public Raw(Profile profile, FxPrompts prompts) {
            super(profile, prompts);
        }

        @Override
        public void open() throws Exception {
            java.net.Proxy proxy = socketProxy(profile, this);
            socket = proxy == null ? new Socket() : new Socket(proxy);
            socket.connect(proxy == null ? new InetSocketAddress(host(profile), port(profile))
                    : InetSocketAddress.createUnresolved(host(profile), port(profile)), TIMEOUT_MS);
            socket.setTcpNoDelay(true);
            // nothing can be added to a raw stream: TCP keep-alive only
            if (profile.effectiveKeepAlive() > 0) socket.setKeepAlive(true);
            setStreams(socket.getInputStream(), socket.getOutputStream());
        }

        @Override
        protected void doClose() {
            try {
                if (socket != null) socket.close();
            } catch (IOException ignored) {
                // closing anyway
            }
        }
    }

    // ================================================================================================================

    public static class Serial extends Connector {
        private SerialPort port;

        public Serial(Profile profile, FxPrompts prompts) {
            super(profile, prompts);
        }

        @Override
        public void open() throws Exception {
            port = SerialPort.getCommPort(profile.serialLine.trim());
            int stopBits = switch (profile.serialStopBits) {
                case ONE -> SerialPort.ONE_STOP_BIT;
                case ONE_AND_HALF -> SerialPort.ONE_POINT_FIVE_STOP_BITS;
                case TWO -> SerialPort.TWO_STOP_BITS;
            };
            int parity = switch (profile.serialParity) {
                case NONE -> SerialPort.NO_PARITY;
                case ODD -> SerialPort.ODD_PARITY;
                case EVEN -> SerialPort.EVEN_PARITY;
                case MARK -> SerialPort.MARK_PARITY;
                case SPACE -> SerialPort.SPACE_PARITY;
            };
            int flow = switch (profile.serialFlowControl) {
                case NONE -> SerialPort.FLOW_CONTROL_DISABLED;
                case XON_XOFF -> SerialPort.FLOW_CONTROL_XONXOFF_IN_ENABLED | SerialPort.FLOW_CONTROL_XONXOFF_OUT_ENABLED;
                case RTS_CTS -> SerialPort.FLOW_CONTROL_RTS_ENABLED | SerialPort.FLOW_CONTROL_CTS_ENABLED;
                case DSR_DTR -> SerialPort.FLOW_CONTROL_DSR_ENABLED | SerialPort.FLOW_CONTROL_DTR_ENABLED;
            };
            port.setComPortParameters(profile.serialSpeed, profile.serialDataBits, stopBits, parity);
            port.setFlowControl(flow);
            port.setComPortTimeouts(SerialPort.TIMEOUT_READ_BLOCKING, 0, 0);
            if (!port.openPort()) {
                throw new IOException("Cannot open serial line " + profile.serialLine
                        + " (in use, or no such port). Available: " + available());
            }
            setStreams(port.getInputStream(), port.getOutputStream());
        }

        private static String available() {
            StringBuilder sb = new StringBuilder();
            for (SerialPort p : SerialPort.getCommPorts()) {
                if (!sb.isEmpty()) sb.append(", ");
                sb.append(p.getSystemPortName());
            }
            return sb.isEmpty() ? "none" : sb.toString();
        }

        @Override
        protected void doClose() {
            if (port != null) port.closePort();
        }
    }
}
