package jterm.term;

import com.jcraft.jsch.Session;
import jterm.files.TestSshServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HostStatsPollerTest {

    @TempDir
    Path dir;

    @Test
    void readsSamplesOverAnExecChannel() throws Exception {
        try (TestSshServer server = new TestSshServer(dir, dir.resolve("hostkey"), true, TestSshServer.LINUX_STATS)) {
            Session session = server.connect();
            List<HostStats> readings = new CopyOnWriteArrayList<>();
            CompletableFuture<String> ended = new CompletableFuture<>();
            new HostStatsPoller(session, 3, new HostStatsPoller.Listener() {
                @Override
                public void stats(HostStats s) {
                    readings.add(s);
                }

                @Override
                public void unavailable(String reason) {
                    ended.complete(reason);
                }
            }).start();
            // the fake host prints two samples, then the command ends
            assertTrue(ended.get(10, TimeUnit.SECONDS).contains("ended"));
            assertEquals(2, readings.size());
            assertTrue(Double.isNaN(readings.get(0).cpu()));
            assertEquals(0.25, readings.get(1).cpu(), 1e-9);
            assertEquals(0.75, readings.get(1).memShare(), 1e-9);
            assertEquals("0.60 0.58 0.59", readings.get(1).load());
            session.disconnect();
        }
    }

    @Test
    void reportsAHostThatCannotRunTheCommand() throws Exception {
        try (TestSshServer server = new TestSshServer(dir, dir.resolve("hostkey"), true)) {
            Session session = server.connect();
            CompletableFuture<String> ended = new CompletableFuture<>();
            new HostStatsPoller(session, 3, new HostStatsPoller.Listener() {
                @Override
                public void stats(HostStats s) {
                    ended.completeExceptionally(new AssertionError("no reading expected"));
                }

                @Override
                public void unavailable(String reason) {
                    ended.complete(reason);
                }
            }).start();
            assertTrue(ended.get(10, TimeUnit.SECONDS).contains("did not answer"));
            session.disconnect();
        }
    }

    @Test
    void stopDisconnectsTheChannelWithoutReporting() throws Exception {
        try (TestSshServer server = new TestSshServer(dir, dir.resolve("hostkey"), true, TestSshServer.LINUX_STATS)) {
            Session session = server.connect();
            List<String> reports = new CopyOnWriteArrayList<>();
            HostStatsPoller p = new HostStatsPoller(session, 3, new HostStatsPoller.Listener() {
                @Override
                public void stats(HostStats s) {
                }

                @Override
                public void unavailable(String reason) {
                    reports.add(reason);
                }
            });
            p.start();
            p.stop();
            Thread.sleep(500);
            assertTrue(reports.isEmpty(), reports.toString());
            session.disconnect();
        }
    }
}
