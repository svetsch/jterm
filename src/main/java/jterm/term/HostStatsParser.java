package jterm.term;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Turns the blocks printed by {@link HostStatsPoller#SCRIPT} into {@link HostStats}. It keeps the counters of the
 * previous sample, so the CPU use and the transfer rates are the averages between two samples.
 */
public final class HostStatsParser {

    /** Whole disks in /proc/diskstats; partitions, loop, ram and device-mapper devices would count bytes twice. */
    private static final Pattern DISK = Pattern.compile("(sd|vd|xvd|hd)[a-z]+|nvme\\d+n\\d+|mmcblk\\d+");
    private static final Pattern SPACES = Pattern.compile("\\s+");

    private long prevTime = -1;
    private long prevCpuTotal = -1;
    private long prevCpuIdle;
    private long prevCpuIoWait;
    private long prevRead = -1;
    private long prevWrite;
    private long prevRx = -1;
    private long prevTx;

    /**
     * @param blocks  the lines of one sample, by section marker: "s" /proc/stat's first line, "m" MemTotal and
     *                MemAvailable from /proc/meminfo, "d" /proc/diskstats, "f" the df -Pk line of /, "n" /proc/net/dev,
     *                "l" /proc/loadavg
     * @param nanoTime when the sample was read
     * @return the reading, or null when the sample has no CPU line (not a Linux host)
     */
    public HostStats parse(Map<String, List<String>> blocks, long nanoTime) {
        long[] cpu = cpu(blocks.getOrDefault("s", List.of()));
        if (cpu == null) return null;
        double seconds = prevTime < 0 ? Double.NaN : (nanoTime - prevTime) / 1e9;

        double cpuUse = Double.NaN;
        double ioWait = Double.NaN;
        if (prevCpuTotal >= 0 && cpu[0] > prevCpuTotal) {
            double dTotal = cpu[0] - prevCpuTotal;
            cpuUse = clamp(1 - (cpu[1] - prevCpuIdle) / dTotal);
            ioWait = clamp((cpu[2] - prevCpuIoWait) / dTotal);
        }
        prevCpuTotal = cpu[0];
        prevCpuIdle = cpu[1];
        prevCpuIoWait = cpu[2];

        Map<String, Long> mem = meminfo(blocks.getOrDefault("m", List.of()));
        long memTotal = mem.getOrDefault("MemTotal", -1L);
        long memAvailable = mem.getOrDefault("MemAvailable", -1L);
        long memUsed = memTotal >= 0 && memAvailable >= 0 ? memTotal - memAvailable : -1;

        long diskUsed = -1;
        long diskTotal = -1;
        List<String> df = blocks.getOrDefault("f", List.of());
        if (!df.isEmpty()) {
            // Filesystem 1024-blocks Used Available Capacity Mounted-on
            String[] f = SPACES.split(df.get(df.size() - 1).trim());
            if (f.length >= 6) {
                long size = number(f[f.length - 5]);
                long used = number(f[f.length - 4]);
                if (size >= 0 && used >= 0) {
                    diskTotal = size * 1024;
                    diskUsed = used * 1024;
                }
            }
        }

        double readRate = Double.NaN;
        double writeRate = Double.NaN;
        long[] io = diskstats(blocks.getOrDefault("d", List.of()));
        if (io != null) {
            if (prevRead >= 0 && seconds > 0 && io[0] >= prevRead && io[1] >= prevWrite) {
                readRate = (io[0] - prevRead) / seconds;
                writeRate = (io[1] - prevWrite) / seconds;
            }
            prevRead = io[0];
            prevWrite = io[1];
        }

        double rxRate = Double.NaN;
        double txRate = Double.NaN;
        long[] net = netdev(blocks.getOrDefault("n", List.of()));
        if (net != null) {
            if (prevRx >= 0 && seconds > 0 && net[0] >= prevRx && net[1] >= prevTx) {
                rxRate = (net[0] - prevRx) / seconds;
                txRate = (net[1] - prevTx) / seconds;
            }
            prevRx = net[0];
            prevTx = net[1];
        }

        List<String> loadLines = blocks.getOrDefault("l", List.of());
        String load = "";
        if (!loadLines.isEmpty()) {
            String[] f = SPACES.split(loadLines.get(0).trim());
            if (f.length >= 3) load = f[0] + " " + f[1] + " " + f[2];
        }

        prevTime = nanoTime;
        return new HostStats(cpuUse, ioWait, memUsed, memTotal, diskUsed, diskTotal, readRate, writeRate,
                rxRate, txRate, load);
    }

    /** @return {total, idle + iowait, iowait} jiffies, or null without a "cpu " line */
    private static long[] cpu(List<String> lines) {
        for (String line : lines) {
            if (!line.startsWith("cpu ")) continue;
            String[] f = SPACES.split(line.trim());
            long total = 0;
            // user nice system idle iowait irq softirq steal (guest time is already in user / nice)
            for (int i = 1; i < Math.min(f.length, 9); i++) total += Math.max(0, number(f[i]));
            long idle = f.length > 4 ? number(f[4]) : 0;
            long iowait = f.length > 5 ? number(f[5]) : 0;
            return new long[]{total, Math.max(0, idle) + Math.max(0, iowait), Math.max(0, iowait)};
        }
        return null;
    }

    /** "MemTotal:  16303520 kB" → MemTotal = bytes. */
    private static Map<String, Long> meminfo(List<String> lines) {
        Map<String, Long> m = new HashMap<>();
        for (String line : lines) {
            int colon = line.indexOf(':');
            if (colon < 0) continue;
            String[] f = SPACES.split(line.substring(colon + 1).trim());
            long v = number(f[0]);
            if (v < 0) continue;
            boolean kb = f.length > 1 && f[1].equalsIgnoreCase("kB");
            m.put(line.substring(0, colon).trim(), kb ? v * 1024 : v);
        }
        return m;
    }

    /** @return {bytes read, bytes written} of the whole disks, or null when none is listed */
    private static long[] diskstats(List<String> lines) {
        long read = 0;
        long written = 0;
        boolean any = false;
        for (String line : lines) {
            // major minor name reads merged sectors-read ms writes merged sectors-written ...
            String[] f = SPACES.split(line.trim());
            if (f.length < 10 || !DISK.matcher(f[2]).matches()) continue;
            long r = number(f[5]);
            long w = number(f[9]);
            if (r < 0 || w < 0) continue;
            read += r * 512;
            written += w * 512;
            any = true;
        }
        return any ? new long[]{read, written} : null;
    }

    /** @return {bytes received, bytes sent} on every interface but lo, or null when none is listed */
    private static long[] netdev(List<String> lines) {
        long rx = 0;
        long tx = 0;
        boolean any = false;
        for (String line : lines) {
            int colon = line.indexOf(':');
            if (colon < 0) continue;
            String name = line.substring(0, colon).trim();
            if (name.equals("lo") || name.contains("|")) continue;
            // rx: bytes packets errs drop fifo frame compressed multicast; tx: bytes ...
            String[] f = SPACES.split(line.substring(colon + 1).trim());
            if (f.length < 9) continue;
            long r = number(f[0]);
            long t = number(f[8]);
            if (r < 0 || t < 0) continue;
            rx += r;
            tx += t;
            any = true;
        }
        return any ? new long[]{rx, tx} : null;
    }

    private static long number(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static double clamp(double v) {
        return Math.max(0, Math.min(1, v));
    }
}
