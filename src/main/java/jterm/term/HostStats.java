package jterm.term;

import java.util.Locale;

/**
 * One reading of a remote Linux host's load, as shown by the host statistics widget. Rates and the CPU use are
 * computed between two samples, so they are {@code NaN} in the first reading; a value the host did not report is
 * {@code NaN} (or -1 for sizes).
 *
 * @param cpu       CPU use since the previous sample, 0..1
 * @param ioWait    share of CPU time spent waiting for I/O since the previous sample, 0..1
 * @param memUsed   memory in use (total minus available), bytes
 * @param memTotal  total memory, bytes
 * @param diskUsed  space used on the root file system, bytes
 * @param diskTotal size of the root file system, bytes
 * @param readRate  bytes read from disks per second
 * @param writeRate bytes written to disks per second
 * @param rxRate    bytes received per second on all interfaces except loopback
 * @param txRate    bytes sent per second on all interfaces except loopback
 * @param load      the 1, 5 and 15 minute load averages, as the host prints them; empty when unknown
 */
public record HostStats(double cpu, double ioWait, long memUsed, long memTotal, long diskUsed, long diskTotal,
                        double readRate, double writeRate, double rxRate, double txRate, String load) {

    public double memShare() {
        return memTotal > 0 && memUsed >= 0 ? (double) memUsed / memTotal : Double.NaN;
    }

    public double diskShare() {
        return diskTotal > 0 && diskUsed >= 0 ? (double) diskUsed / diskTotal : Double.NaN;
    }

    /** "1.2G", "340K", "12B": a byte count in 1024 steps, short enough for a status bar. */
    public static String bytes(double b) {
        if (Double.isNaN(b) || b < 0) return "–";
        String[] units = {"B", "K", "M", "G", "T", "P"};
        int u = 0;
        while (b >= 1000 && u < units.length - 1) {
            b /= 1024;
            u++;
        }
        return (u == 0 || b >= 10 ? String.format(Locale.ROOT, "%.0f", b) : String.format(Locale.ROOT, "%.1f", b))
                + units[u];
    }

    /** "42%" or "–". */
    public static String percent(double share) {
        return Double.isNaN(share) ? "–" : Math.round(share * 100) + "%";
    }
}
