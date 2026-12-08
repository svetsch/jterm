package jterm.term;

import jterm.model.Profile;
import jterm.putty.SessionMapper;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KeepAliveTest {

    /** A connection whose output is captured, with a counter for keep-alive packets. */
    private static final class Captured extends Connector {
        final ByteArrayOutputStream sent = new ByteArrayOutputStream();
        final AtomicInteger packets = new AtomicInteger();
        final boolean packet;

        Captured(Profile p, boolean packet) {
            super(p, null);
            this.packet = packet;
        }

        @Override
        public void open() throws IOException {
            setStreams(new PipedInputStream(new PipedOutputStream()), sent);
        }

        @Override
        protected boolean hasKeepAlivePacket() {
            return packet;
        }

        @Override
        protected void sendKeepAlive() {
            packets.incrementAndGet();
        }

        @Override
        protected void doClose() {
        }

        String text() {
            synchronized (writeLock) {
                return sent.toString(StandardCharsets.UTF_8);
            }
        }
    }

    @Test
    void unescapesAntiIdleText() {
        assertEquals("ls\r", Profile.unescape("ls\\r"));
        assertEquals("\0\t\n\u001B\\", Profile.unescape("\\0\\t\\n\\e\\\\"));
        assertEquals("A z", Profile.unescape("\\x41 z"));
        assertEquals("\\q \\x4", Profile.unescape("\\q \\x4"));
        assertEquals("end\\", Profile.unescape("end\\"));
    }

    @Test
    void defaults() {
        Profile p = new Profile();
        assertEquals(Profile.DEFAULT_KEEP_ALIVE, p.effectiveKeepAlive());
        assertEquals(0, p.effectiveAntiIdleSeconds());
        assertEquals("\0", p.effectiveAntiIdleText());
        p.keepAliveSeconds = 0;
        assertEquals(0, p.effectiveKeepAlive());
    }

    @Test
    void antiIdleSendsTheTextOnlyWhenNothingWasTyped() throws Exception {
        Profile p = new Profile();
        p.antiIdleSeconds = 1;
        p.antiIdleText = "x\\r";
        Captured c = new Captured(p, false);
        c.open();
        c.startTimers();
        // typing keeps it quiet
        for (int i = 0; i < 6; i++) {
            c.write("a");
            Thread.sleep(300);
        }
        assertFalse(c.text().contains("x"), c.text());
        // then idle: the text comes after about a second, and again a second later
        Thread.sleep(2600);
        c.close();
        String out = c.text();
        assertTrue(out.startsWith("aaaaaax\r"), out);
        assertTrue(out.split("x\r", -1).length - 1 >= 2, out);
        int after = out.length();
        Thread.sleep(1500);
        assertEquals(after, c.text().length(), "nothing is sent after close");
    }

    @Test
    void keepAlivePacketsFollowTheInterval() throws Exception {
        Profile p = new Profile();
        p.keepAliveSeconds = 1;
        Captured c = new Captured(p, true);
        c.open();
        c.startTimers();
        Thread.sleep(2500);
        c.close();
        assertTrue(c.packets.get() >= 2, "packets: " + c.packets.get());
        assertEquals("", c.text(), "keep-alive packets are not terminal input");

        Profile off = new Profile();
        off.keepAliveSeconds = 0;
        Captured none = new Captured(off, true);
        none.open();
        none.startTimers();
        Thread.sleep(1500);
        none.close();
        assertEquals(0, none.packets.get());
    }

    @Test
    void telnetSendsNop() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            Profile p = new Profile();
            p.protocol = Profile.Protocol.TELNET;
            p.host = "127.0.0.1";
            p.port = server.getLocalPort();
            p.keepAliveSeconds = 1;
            SocketConnectors.Telnet t = new SocketConnectors.Telnet(jterm.store.Inheritance.withDefaults(p), null);
            Thread client = new Thread(() -> {
                try {
                    t.open();
                    t.startTimers();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
            client.start();
            try (Socket s = server.accept()) {
                s.setSoTimeout(5000);
                InputStream in = s.getInputStream();
                long end = System.currentTimeMillis() + 4000;
                int prev = -1;
                boolean nop = false;
                while (!nop && System.currentTimeMillis() < end) {
                    int b = in.read();
                    if (b < 0) break;
                    nop = prev == 0xFF && b == 0xF1; // IAC NOP
                    prev = b;
                }
                assertTrue(nop, "no IAC NOP received");
            } finally {
                t.close();
            }
        }
    }

    @Test
    void puttyKeepAliveOnlyWhenSet() {
        Profile p = new Profile();
        p.protocol = Profile.Protocol.SSH;
        p.host = "h";
        assertFalse(SessionMapper.registryOnlyValues(p, "", "").containsKey("PingIntervalSecs"));
        p.keepAliveSeconds = 45;
        Map<String, Object> v = SessionMapper.registryOnlyValues(p, "", "");
        assertEquals(45, v.get("PingIntervalSecs"));
        assertEquals(0, v.get("PingInterval"));
        assertEquals(150, SessionMapper.keepAliveSeconds(Map.of("PingInterval", 2, "PingIntervalSecs", 30)));
        assertEquals(0, SessionMapper.keepAliveSeconds(Map.of()));
    }
}
