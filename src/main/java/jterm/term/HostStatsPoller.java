package jterm.term;

import com.jcraft.jsch.ChannelExec;
import com.jcraft.jsch.Session;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the load of a Linux host over an open SSH session. One exec channel runs a small shell loop for the life
 * of the connection, printing /proc counters every few seconds, so no new channel is opened per reading. On a host
 * without /proc (BSD, macOS, Windows) the first sample has no CPU line and the poller stops.
 */
public final class HostStatsPoller {

    /** Callbacks, called on the poller's thread. */
    public interface Listener {
        void stats(HostStats stats);

        /** Called once when the poller stops on its own; not called after {@link #stop()}. */
        void unavailable(String reason);
    }

    /**
     * The remote loop. It runs under sh so it works whatever the login shell is (fish, csh). Each sample is a set of
     * blocks, each starting with a marker line "@x", and ends with "@e". When the channel closes, the next echo fails
     * with SIGPIPE and the loop ends.
     */
    static String script(int intervalSeconds) {
        String body = "export LC_ALL=C; while :; do "
                + "echo @s; head -n 1 /proc/stat; "
                + "echo @m; grep -E \"^(MemTotal|MemAvailable):\" /proc/meminfo; "
                + "echo @d; cat /proc/diskstats; "
                + "echo @f; df -Pk / | tail -n 1; "
                + "echo @n; cat /proc/net/dev; "
                + "echo @l; cat /proc/loadavg; "
                + "echo @e; sleep " + intervalSeconds + "; done";
        return "sh -c '" + body + "' 2>/dev/null";
    }

    private final Session session;
    private final int intervalSeconds;
    private final Listener listener;
    private volatile boolean stopped;
    private volatile ChannelExec channel;

    public HostStatsPoller(Session session, int intervalSeconds, Listener listener) {
        this.session = session;
        this.intervalSeconds = Math.max(1, intervalSeconds);
        this.listener = listener;
    }

    public void start() {
        Thread t = new Thread(this::run, "jterm-host-stats");
        t.setDaemon(true);
        t.start();
    }

    public void stop() {
        stopped = true;
        ChannelExec c = channel;
        if (c != null) c.disconnect();
    }

    private void run() {
        HostStatsParser parser = new HostStatsParser();
        try {
            ChannelExec c = (ChannelExec) session.openChannel("exec");
            c.setCommand(script(intervalSeconds));
            c.setInputStream(null);
            BufferedReader in = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8));
            channel = c;
            if (stopped) {
                c.disconnect();
                return;
            }
            c.connect(15_000);
            Map<String, List<String>> blocks = new HashMap<>();
            List<String> current = null;
            boolean first = true;
            String line;
            while (!stopped && (line = in.readLine()) != null) {
                if (line.length() == 2 && line.charAt(0) == '@') {
                    String marker = line.substring(1);
                    if (marker.equals("e")) {
                        HostStats s = parser.parse(blocks, System.nanoTime());
                        if (s == null && first) {
                            if (!stopped) listener.unavailable("The host has no /proc file system: host statistics "
                                    + "need a Linux server.");
                            return;
                        }
                        first = false;
                        if (s != null && !stopped) listener.stats(s);
                        blocks = new HashMap<>();
                        current = null;
                    } else {
                        current = blocks.computeIfAbsent(marker, k -> new ArrayList<>());
                    }
                } else if (current != null) {
                    current.add(line);
                }
            }
            if (!stopped) listener.unavailable(first ? "The host did not answer the statistics command."
                    : "The statistics command ended.");
        } catch (Exception e) {
            if (!stopped) listener.unavailable("Cannot read the host statistics: "
                    + (e.getMessage() == null ? e.toString() : e.getMessage()));
        } finally {
            ChannelExec c = channel;
            if (c != null) c.disconnect();
        }
    }
}
