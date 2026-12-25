package com.newera.launcher.core;

/** Where the drawing stands in the one-color layer of an app icon. Every app leaves another margin around it. */
public record SymbolBox(int left, int top, int right, int bottom) {
    private static final int VISIBLE = 64;

    /**
     * @param pixels a square picture of the layer as the icon shows it, ARGB
     * @return the smallest box around the drawing, or null if the layer is empty or only a filled area,
     *         which would be a block without a meaning on the card
     */
    public static SymbolBox find(int[] pixels, int side) {
        int left = side, top = side, right = 0, bottom = 0, seen = 0;
        for (int y = 0; y < side; y++) for (int x = 0; x < side; x++) {
            if (pixels[y * side + x] >>> 24 < VISIBLE) continue;
            seen++;
            left = Math.min(left, x);
            right = Math.max(right, x + 1);
            top = Math.min(top, y);
            bottom = Math.max(bottom, y + 1);
        }
        if (seen < side * side / 100) return null;
        SymbolBox box = new SymbolBox(left, top, right, bottom);
        boolean large = Math.min(box.width(), box.height()) > side * .8f;
        return large && seen > box.width() * box.height() * .75f ? null : box;
    }

    public int width() { return right - left; }
    public int height() { return bottom - top; }
}
