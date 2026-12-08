package jterm.ui;

import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.collections.ListChangeListener;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.input.MouseEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * The connection tabs, in one or more tab panes side by side or one above the other, so several connections can be
 * seen at the same time. The panes sit in nested split panes. New connections open in the active pane: the one last
 * clicked or focused. A pane that loses its last tab is removed, unless it is the only one.
 */
final class Workspace {

    private final SplitPane root = new SplitPane();
    private final List<TabPane> panes = new ArrayList<>();
    private final ObjectProperty<TabPane> active = new SimpleObjectProperty<>();
    /** The selected tab of the active pane. */
    private final ObjectProperty<Tab> selected = new SimpleObjectProperty<>();
    private final IntegerProperty tabCount = new SimpleIntegerProperty();

    Workspace() {
        root.getStyleClass().add("workspace");
        TabPane first = newPane();
        root.getItems().add(first);
        setActive(first);
    }

    Node node() {
        return root;
    }

    /** The tab whose connection the file panel, the status bar and the menus act on. */
    ReadOnlyObjectProperty<Tab> selectedTabProperty() {
        return selected;
    }

    Tab selectedTab() {
        return selected.get();
    }

    BooleanBinding emptyProperty() {
        return Bindings.equal(0, tabCount);
    }

    int paneCount() {
        return panes.size();
    }

    /** Every tab, pane after pane. */
    List<Tab> tabs() {
        List<Tab> all = new ArrayList<>();
        for (TabPane p : panes) all.addAll(p.getTabs());
        return all;
    }

    /** Adds a tab to the active pane, at the end, and selects it. */
    void add(Tab tab) {
        TabPane p = active.get();
        add(tab, p, p.getTabs().size());
    }

    /** Adds a tab next to another one (in the same pane), and selects it. */
    void addAfter(Tab tab, Tab neighbour) {
        TabPane p = neighbour.getTabPane() != null && panes.contains(neighbour.getTabPane())
                ? neighbour.getTabPane() : active.get();
        add(tab, p, p.getTabs().indexOf(neighbour) + 1);
    }

    private void add(Tab tab, TabPane pane, int index) {
        pane.getTabs().add(Math.max(0, Math.min(index, pane.getTabs().size())), tab);
        pane.getSelectionModel().select(tab);
        setActive(pane);
    }

    void remove(Tab tab) {
        if (tab.getTabPane() != null) tab.getTabPane().getTabs().remove(tab);
    }

    void select(Tab tab) {
        TabPane p = tab.getTabPane();
        if (p == null) return;
        p.getSelectionModel().select(tab);
        setActive(p);
    }

    /** True when the tab can go to a new pane: its pane has other tabs to keep. */
    boolean canSplit(Tab tab) {
        return tab.getTabPane() != null && tab.getTabPane().getTabs().size() > 1;
    }

    /**
     * Moves a tab to a new pane to the right of ({@link Orientation#HORIZONTAL}) or under ({@link Orientation#VERTICAL})
     * its pane.
     */
    void split(Tab tab, Orientation orientation) {
        TabPane from = tab.getTabPane();
        if (from == null || !canSplit(tab)) return;
        TabPane to = newPane();
        SplitPane parent = parentOf(from);
        int index = parent.getItems().indexOf(from);
        if (parent.getItems().size() == 1 || parent.getOrientation() == orientation) {
            parent.setOrientation(orientation);
            parent.getItems().add(index + 1, to);
            spreadEvenly(parent);
        } else {
            double[] positions = parent.getDividerPositions();
            SplitPane nested = new SplitPane();
            nested.setOrientation(orientation);
            parent.getItems().set(index, nested);
            nested.getItems().setAll(from, to);
            parent.setDividerPositions(positions);
        }
        moveTab(tab, to);
    }

    /** Moves a tab to the next pane (the first one after the last). */
    void moveToNextPane(Tab tab) {
        TabPane from = tab.getTabPane();
        if (from == null || panes.size() < 2) return;
        TabPane to = panes.get((panes.indexOf(from) + 1) % panes.size());
        moveTab(tab, to);
    }

    /** Shows every tab in its own pane, in a grid of about as many columns as rows. */
    void tileAll() {
        List<Tab> all = tabs();
        Tab keep = selected.get();
        if (all.size() < 2) return;
        int cols = (int) Math.ceil(Math.sqrt(all.size()));
        int rows = (int) Math.ceil(all.size() / (double) cols);
        detachAll();
        int next = 0;
        if (rows == 1) {
            root.setOrientation(Orientation.HORIZONTAL);
            for (Tab t : all) root.getItems().add(paneWith(t));
        } else {
            root.setOrientation(Orientation.VERTICAL);
            for (int r = 0; r < rows; r++) {
                SplitPane row = new SplitPane();
                row.setOrientation(Orientation.HORIZONTAL);
                for (int c = 0; c < cols && next < all.size(); c++) row.getItems().add(paneWith(all.get(next++)));
                spreadEvenly(row);
                root.getItems().add(row);
            }
        }
        spreadEvenly(root);
        TabPane activePane = keep != null && keep.getTabPane() != null ? keep.getTabPane() : panes.get(0);
        setActive(activePane);
    }

    /** Puts every tab back in a single pane. */
    void mergeAll() {
        if (panes.size() < 2) return;
        List<Tab> all = tabs();
        Tab keep = selected.get();
        detachAll();
        TabPane only = newPane();
        root.setOrientation(Orientation.HORIZONTAL);
        root.getItems().setAll(only);
        only.getTabs().setAll(all);
        if (keep != null) only.getSelectionModel().select(keep);
        setActive(only);
    }

    /** Gives the keyboard focus to the next pane's selected tab. */
    void focusNextPane() {
        if (panes.size() < 2) return;
        TabPane next = panes.get((panes.indexOf(active.get()) + 1) % panes.size());
        setActive(next);
    }

    // ---- internals ---------------------------------------------------------------------------------------------

    private TabPane newPane() {
        TabPane p = new TabPane();
        p.getStyleClass().add("workspace-pane");
        p.setTabClosingPolicy(TabPane.TabClosingPolicy.ALL_TABS);
        // connection tabs can be dragged to another position
        p.setTabDragPolicy(TabPane.TabDragPolicy.REORDER);
        p.addEventFilter(MouseEvent.MOUSE_PRESSED, e -> setActive(p));
        p.focusWithinProperty().addListener((o, a, b) -> {
            if (b) setActive(p);
        });
        p.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> {
            if (active.get() == p) selected.set(b);
        });
        p.getTabs().addListener((ListChangeListener<Tab>) c -> {
            updateCount();
            // a closed tab's pane goes away; later, so the tab pane finishes handling the close first
            if (p.getTabs().isEmpty()) Platform.runLater(() -> removeIfEmpty(p));
        });
        panes.add(p);
        updateStyles();
        return p;
    }

    private TabPane paneWith(Tab tab) {
        TabPane p = newPane();
        p.getTabs().add(tab);
        return p;
    }

    private void moveTab(Tab tab, TabPane to) {
        TabPane from = tab.getTabPane();
        if (from == to) return;
        if (from != null) from.getTabs().remove(tab);
        to.getTabs().add(tab);
        to.getSelectionModel().select(tab);
        setActive(to);
    }

    private void setActive(TabPane p) {
        if (!panes.contains(p)) return;
        active.set(p);
        selected.set(p.getSelectionModel().getSelectedItem());
        updateStyles();
    }

    /** Marks the active pane when there are several. */
    private void updateStyles() {
        for (TabPane p : panes) {
            p.getStyleClass().remove("active-pane");
            if (panes.size() > 1 && p == active.get()) p.getStyleClass().add("active-pane");
        }
    }

    private void updateCount() {
        int n = 0;
        for (TabPane p : panes) n += p.getTabs().size();
        tabCount.set(n);
    }

    private void removeIfEmpty(TabPane p) {
        if (!p.getTabs().isEmpty() || panes.size() < 2 || !panes.contains(p)) return;
        SplitPane parent = parentOf(p);
        parent.getItems().remove(p);
        panes.remove(p);
        collapse(parent);
        if (active.get() == p) setActive(panes.get(0));
        updateStyles();
        updateCount();
    }

    /** A split pane left with one item is replaced by that item. */
    private void collapse(SplitPane s) {
        if (s.getItems().size() != 1) return;
        Node only = s.getItems().get(0);
        if (s == root) {
            if (only instanceof SplitPane inner) {
                double[] positions = inner.getDividerPositions();
                root.setOrientation(inner.getOrientation());
                root.getItems().setAll(new ArrayList<>(inner.getItems()));
                root.setDividerPositions(positions);
            }
            return;
        }
        SplitPane parent = parentOf(s);
        if (parent == null) return;
        double[] positions = parent.getDividerPositions();
        s.getItems().clear();
        parent.getItems().set(parent.getItems().indexOf(s), only);
        parent.setDividerPositions(positions);
    }

    /** Empties every pane and the split panes, keeping the tabs alive (they are re-added by the caller). */
    private void detachAll() {
        for (TabPane p : panes) p.getTabs().clear();
        panes.clear();
        root.getItems().clear();
    }

    private SplitPane parentOf(Node n) {
        return parentOf(root, n);
    }

    private static SplitPane parentOf(SplitPane s, Node n) {
        if (s.getItems().contains(n)) return s;
        for (Node child : s.getItems()) {
            if (child instanceof SplitPane inner) {
                SplitPane r = parentOf(inner, n);
                if (r != null) return r;
            }
        }
        return null;
    }

    private static void spreadEvenly(SplitPane s) {
        int n = s.getItems().size();
        double[] positions = new double[Math.max(0, n - 1)];
        for (int i = 0; i < positions.length; i++) positions[i] = (i + 1) / (double) n;
        s.setDividerPositions(positions);
    }
}
