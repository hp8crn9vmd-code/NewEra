package com.headswap.desk.component.api;

/** Shared pixel-space geometry for a future negotiated edge-aware workspace.
 * No Android dependencies, no Binder calls, and no permission decisions. */
public final class WorkspaceBounds {
    private WorkspaceBounds() {}
    public enum Edge { BOTTOM, TOP, LEFT, RIGHT }
    public static final int MIN_PANE = 128, MIN_RATIO = 250, MAX_RATIO = 750;
    public record Rect(int left, int top, int width, int height) {}
    public record Layout(Rect content, Rect dock, Rect first, Rect second, boolean horizontal) {}

    public static int clampDockThickness(int axis, int requested, int maximum) {
        if (axis <= 0 || maximum < 0) return 0;
        return Math.max(0, Math.min(requested, Math.min(maximum, axis / 5)));
    }

    /** Returns null for invalid/insufficient geometry. The split coordinates are
     * absolute in the owned projection, not in the physical phone display. */
    public static Layout measure(int width, int height, Edge edge, int requested,
                                 int maximum, int ratio) {
        if (width < MIN_PANE || width > 3840 || height < MIN_PANE || height > 2160
                || edge == null || requested < 0 || maximum < 0
                || ratio < MIN_RATIO || ratio > MAX_RATIO) return null;
        boolean side = edge == Edge.LEFT || edge == Edge.RIGHT;
        int size = clampDockThickness(side ? width : height, requested, maximum);
        int x = edge == Edge.LEFT ? size : 0;
        int y = edge == Edge.TOP ? size : 0;
        int cw = width - (side ? size : 0);
        int ch = height - (side ? 0 : size);
        Rect content = new Rect(x, y, cw, ch);
        Rect dock = switch (edge) {
            case BOTTOM -> new Rect(0, ch, width, size);
            case TOP -> new Rect(0, 0, width, size);
            case LEFT -> new Rect(0, 0, size, height);
            case RIGHT -> new Rect(cw, 0, size, height);
        };
        boolean horizontal = cw >= ch;
        int axis = horizontal ? cw : ch;
        int cross = horizontal ? ch : cw;
        if (axis < MIN_PANE * 2 || cross < MIN_PANE) return null;
        int a = Math.max(MIN_PANE, Math.min(axis - MIN_PANE, (int)((long)axis * ratio / 1000)));
        Rect first = horizontal ? new Rect(x,y,a,ch) : new Rect(x,y,cw,a);
        Rect second = horizontal ? new Rect(x+a,y,axis-a,ch) : new Rect(x,y+a,cw,axis-a);
        return new Layout(content, dock, first, second, horizontal);
    }
}
