package jterm.ui;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;
import jterm.term.HostStats;

/**
 * A compact view of a remote host's load: CPU, memory and root disk use as small bars, then the disk and network
 * transfer rates. The details are in its tooltip. Shown in a connection's toolbar or in the window's status bar.
 */
final class HostStatsWidget {

    private static final double BAR_WIDTH = 34;

    private final HBox box = new HBox(10);
    private final Meter cpu = new Meter("CPU");
    private final Meter mem = new Meter("MEM");
    private final Meter disk = new Meter("DISK");
    private final Label io = new Label();
    private final Label net = new Label();
    private final Label message = new Label();
    private final Tooltip tooltip = new Tooltip();

    HostStatsWidget() {
        box.getStyleClass().add("host-stats");
        box.setAlignment(Pos.CENTER_LEFT);
        io.getStyleClass().add("host-stats-rate");
        net.getStyleClass().add("host-stats-rate");
        message.getStyleClass().add("host-stats-message");
        tooltip.setShowDelay(Duration.millis(300));
        tooltip.setShowDuration(Duration.INDEFINITE);
        Tooltip.install(box, tooltip);
        waiting();
    }

    Node node() {
        return box;
    }

    /** Before the first reading. */
    void waiting() {
        message.setText("Reading host statistics...");
        tooltip.setText("The CPU use and the transfer rates appear after the second reading.");
        box.getChildren().setAll(message);
    }

    void unavailable(String reason) {
        message.setText("Host stats n/a");
        tooltip.setText(reason);
        box.getChildren().setAll(message);
    }

    void show(HostStats s) {
        cpu.set(s.cpu());
        mem.set(s.memShare());
        disk.set(s.diskShare());
        io.setText("IO ↓" + HostStats.bytes(s.readRate()) + " ↑" + HostStats.bytes(s.writeRate()));
        net.setText("NET ↓" + HostStats.bytes(s.rxRate()) + " ↑" + HostStats.bytes(s.txRate()));
        if (box.getChildren().size() != 5) box.getChildren().setAll(cpu.node, mem.node, disk.node, io, net);
        tooltip.setText("CPU " + HostStats.percent(s.cpu()) + " (I/O wait " + HostStats.percent(s.ioWait()) + ")"
                + (s.load().isEmpty() ? "" : "\nLoad average " + s.load())
                + "\nMemory " + HostStats.bytes(s.memUsed()) + " used of " + HostStats.bytes(s.memTotal())
                + "\nRoot file system " + HostStats.bytes(s.diskUsed()) + " used of " + HostStats.bytes(s.diskTotal())
                + "\nDisk read " + HostStats.bytes(s.readRate()) + "/s, write " + HostStats.bytes(s.writeRate()) + "/s"
                + "\nNetwork in " + HostStats.bytes(s.rxRate()) + "/s, out " + HostStats.bytes(s.txRate()) + "/s");
    }

    /** "CPU [███   ] 42%": a label, a small bar coloured by level, and the value. */
    private static final class Meter {
        final HBox node;
        final Region fill = new Region();
        final Label value = new Label();

        Meter(String name) {
            Label label = new Label(name);
            label.getStyleClass().add("host-stats-name");
            StackPane bar = new StackPane(fill);
            bar.getStyleClass().add("host-stats-bar");
            bar.setAlignment(Pos.CENTER_LEFT);
            bar.setMinSize(BAR_WIDTH, 8);
            bar.setPrefSize(BAR_WIDTH, 8);
            bar.setMaxSize(BAR_WIDTH, 8);
            fill.setMaxHeight(Double.MAX_VALUE);
            value.getStyleClass().add("host-stats-value");
            value.setMinWidth(30);
            node = new HBox(4, label, bar, value);
            node.setAlignment(Pos.CENTER_LEFT);
        }

        void set(double share) {
            double s = Double.isNaN(share) ? 0 : Math.max(0, Math.min(1, share));
            fill.setMinWidth(BAR_WIDTH * s);
            fill.setPrefWidth(BAR_WIDTH * s);
            fill.setMaxWidth(BAR_WIDTH * s);
            fill.getStyleClass().setAll("host-stats-fill",
                    Double.isNaN(share) ? "level-none" : s >= 0.9 ? "level-high" : s >= 0.7 ? "level-mid" : "level-low");
            value.setText(HostStats.percent(share));
        }
    }
}
