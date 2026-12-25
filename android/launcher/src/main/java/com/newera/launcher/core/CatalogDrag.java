package com.newera.launcher.core;

/** A divider gesture changes a requested ratio, never unconfirmed window bounds. */
public final class CatalogDrag {
    private CatalogDrag() {}
    public static int ratio(int axis, int catalogSize, float delta, boolean catalogTrailing) {
        if (axis <= 0 || catalogSize <= 0 || catalogSize >= axis || !Float.isFinite(delta)) return -1;
        double size = axis - catalogSize + (catalogTrailing ? delta : -delta);
        return (int)Math.max(250, Math.min(750, Math.round(size*1000/axis)));
    }

    /** Snapshot of the confirmed workspace and its owning session. */
    public record Geometry(int session, long ticket, boolean horizontal, int workspaceWidth,
                           int workspaceHeight, int left, int top, int width, int height) {
        int axis() { return horizontal ? workspaceWidth : workspaceHeight; }
        int catalogSize() { return horizontal ? width : height; }
    }

    /** A resize is valid only while the original confirmed geometry and pointer are unchanged. */
    public record Gesture(Geometry geometry, int pointer, float start) {
        public static Gesture begin(Geometry geometry, int pointer, float start) {
            if (geometry == null || pointer < 0 || !Float.isFinite(start) ||
                    ratio(geometry.axis(), geometry.catalogSize(), 0, true) < 0) return null;
            return new Gesture(geometry, pointer, start);
        }

        public boolean matches(Geometry current, int currentPointer) {
            return geometry.equals(current) && pointer == currentPointer;
        }

        public int preview(Geometry current, int currentPointer, float point) {
            return matches(current, currentPointer)
                    ? ratio(geometry.axis(), geometry.catalogSize(), point - start, true) : -1;
        }

        public int finish(Geometry current, int currentPointer, float point, float minimumDistance) {
            if (!Float.isFinite(minimumDistance) || minimumDistance < 0 ||
                    !Float.isFinite(point) || Math.abs(point - start) < minimumDistance) return -1;
            return preview(current, currentPointer, point);
        }
    }
}
