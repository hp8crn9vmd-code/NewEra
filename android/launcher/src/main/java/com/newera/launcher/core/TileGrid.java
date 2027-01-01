package com.newera.launcher.core;

/**
 * The page with all apps: whole rows that fill the height, so that no row is cut at the bar. Every tile has the same
 * height with room for two lines of the name. A long name therefore never reaches into the row below. All values are
 * in the unit of the arguments.
 */
public record TileGrid(int columns, int tileHeight, int icon, int name) {
    public static final int MAX_COLUMNS = 10;

    /** What a tile needs besides its icon when its name has this size. */
    public interface Rest { int of(int name); }

    /** The largest names that take nothing from the icons and the number of rows. {@code names} are from small to large. */
    public static TileGrid measure(int width, int height, int gap, int minWidth, int[] names, Rest rest, int smallest, int largest) {
        TileGrid best = null;
        for (int name : names) {
            TileGrid next = measure(width, height, gap, minWidth, name, rest.of(name), smallest, largest);
            if (best != null && (next.icon < best.icon || next.tileHeight != best.tileHeight)) break;
            best = next;
        }
        return best;
    }

    /**
     * @param minWidth  the narrowest tile
     * @param rest      what a tile needs besides its icon: two lines of the name and the space around them
     * @param smallest  the smallest and the largest icon
     */
    public static TileGrid measure(int width, int height, int gap, int minWidth, int name, int rest, int smallest, int largest) {
        int columns = Math.max(1, Math.min(MAX_COLUMNS, (width + gap) / Math.max(1, minWidth + gap)));
        int rows = Math.max(1, (height + gap) / Math.max(1, smallest + rest + gap));
        int share = (height + gap) / rows - gap;
        // On a page lower than one tile the tile keeps its size and the page scrolls.
        int tile = Math.max(smallest + rest, share);
        // Space that no icon needs becomes air inside the tiles. The row at the lower edge stays whole.
        return new TileGrid(columns, tile, Math.min(largest, tile - rest), name);
    }

    /** How far to scroll so that the page starts with a whole row. {@code top} is the offset of the first visible row. */
    public static int rowSnap(int top, int rowHeight, int gap) {
        int hidden = -top;
        if (hidden <= 0 || rowHeight <= 0) return 0;
        int step = rowHeight + gap;
        return hidden * 2 < step ? -hidden : step - hidden;
    }
}
