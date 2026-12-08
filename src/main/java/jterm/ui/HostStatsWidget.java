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

import java.util.List;

/**
 * A compact view of a remote host's load: CPU, memory and root disk use as small bars, then the disk and network
 * transfer rates. The details are in its tooltip. Shown in a connection's toolbar or in the window's status bar.
 * In a narrow toolbar (a split pane) it drops the rates, then the meters from the right, to stay visible.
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
    /** Width the widget may take; {@link Double#MAX_VALUE} when it is not limited. */
    private double room = Double.MAX_VALUE;
    private boolean showingStats;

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
        showMessage();
    }

    void unavailable(String reason) {
        message.setText("Host stats n/a");
        tooltip.setText(reason);
        showMessage();
    }

    /** Limits the widget to the given width, dropping the parts that do not fit. */
    void fit(double width) {
        room = width > 0 ? width : 0;
        if (showingStats) layoutParts();
        else message.setMaxWidth(room);
    }

    private void showMessage() {
        showingStats = false;
        message.setMaxWidth(room);
        box.getChildren().setAll(message);
    }

    /** The richest set of parts that fits in {@link #room}: rates, then the disk, memory and CPU meters. */
    private void layoutParts() {
        List<List<Node>> choices = List.of(List.of(cpu.node, mem.node, disk.node, io, net),
                List.of(cpu.node, mem.node, disk.node, io), List.of(cpu.node, mem.node, disk.node),
                List.of(cpu.node, mem.node), List.of(cpu.node));
        List<Node> parts = List.of();
        for (List<Node> c : choices) {
            if (width(c) <= room) {
                parts = c;
                break;
            }
        }
        if (!box.getChildren().equals(parts)) box.getChildren().setAll(parts);
    }

    private double width(List<Node> parts) {
        double w = box.getSpacing() * (parts.size() - 1);
        for (Node n : parts) w += n.prefWidth(-1);
        return w;
    }

    void show(HostStats s) {
        cpu.set(s.cpu());
        mem.set(s.memShare());
        disk.set(s.diskShare());
        io.setText("IO ↓" + HostStats.bytes(s.readRate()) + " ↑" + HostStats.bytes(s.writeRate()));
        net.setText("NET ↓" + HostStats.bytes(s.rxRate()) + " ↑" + HostStats.bytes(s.txRate()));
        showingStats = true;
        layoutParts();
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
