package jterm.term;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HostStatsParserTest {

    private static Map<String, List<String>> sample(long user, long idle, long iowait, long sectorsRead,
                                                    long sectorsWritten, long rx, long tx) {
        return Map.of(
                "s", List.of("cpu  " + user + " 0 0 " + idle + " " + iowait + " 0 0 0 0 0"),
                "m", List.of("MemTotal:       16000000 kB", "MemAvailable:    4000000 kB"),
                "d", List.of(
                        "   8       0 sda 100 0 " + sectorsRead + " 0 50 0 " + sectorsWritten + " 0 0 0 0",
                        "   8       1 sda1 100 0 " + sectorsRead + " 0 50 0 " + sectorsWritten + " 0 0 0 0",
                        "   7       0 loop0 10 0 999999 0 0 0 0 0 0 0 0"),
                "f", List.of("/dev/sda1        102400000 51200000  51200000      50% /"),
                "n", List.of(
                        "Inter-|   Receive                                                |  Transmit",
                        " face |bytes    packets errs drop fifo frame compressed multicast|bytes    packets",
                        "    lo: 99999 0 0 0 0 0 0 0 99999 0 0 0 0 0 0 0",
                        "  eth0: " + rx + " 0 0 0 0 0 0 0 " + tx + " 0 0 0 0 0 0 0"),
                "l", List.of("0.52 0.58 0.59 1/389 12345"));
    }

    @Test
    void firstSampleHasSizesButNoRates() {
        HostStats s = new HostStatsParser().parse(sample(100, 900, 0, 0, 0, 0, 0), 0);
        assertTrue(Double.isNaN(s.cpu()));
        assertTrue(Double.isNaN(s.readRate()));
        assertEquals(0.75, s.memShare(), 1e-9);
        assertEquals(0.5, s.diskShare(), 1e-9);
        assertEquals(102400000L * 1024, s.diskTotal());
        assertEquals("0.52 0.58 0.59", s.load());
    }

    @Test
    void ratesAreComputedBetweenSamplesCountingWholeDisksOnly() {
        HostStatsParser p = new HostStatsParser();
        p.parse(sample(100, 900, 0, 0, 0, 1000, 2000), 0);
        // 2 s later: 100 more busy jiffies, 300 more idle (of which 100 iowait)
        HostStats s = p.parse(sample(200, 1100, 100, 4096, 2048, 5000, 4000), 2_000_000_000L);
        assertEquals(0.25, s.cpu(), 1e-9);
        assertEquals(0.25, s.ioWait(), 1e-9);
        assertEquals(4096 * 512 / 2.0, s.readRate(), 1e-9);
        assertEquals(2048 * 512 / 2.0, s.writeRate(), 1e-9);
        assertEquals(2000, s.rxRate(), 1e-9);
        assertEquals(1000, s.txRate(), 1e-9);
    }

    @Test
    void noCpuLineMeansNotLinux() {
        assertNull(new HostStatsParser().parse(Map.of("m", List.of("MemTotal: 1 kB")), 0));
    }

    @Test
    void formatsBytesShortly() {
        assertEquals("12B", HostStats.bytes(12));
        assertEquals("1.5K", HostStats.bytes(1536));
        assertEquals("340K", HostStats.bytes(340 * 1024));
        assertEquals("1.2G", HostStats.bytes(1.2 * 1024 * 1024 * 1024));
        assertEquals("–", HostStats.bytes(Double.NaN));
        assertEquals("42%", HostStats.percent(0.42));
    }
}
