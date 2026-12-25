package com.newera.launcher.core;

/**
 * Catalog divider band (). The touch target meets the 48 dp guidance while the visible
 * strip stays 24 dp. The extra touch area overlaps only the catalog's own padding, so the
 * divider never covers a catalog control. All values are in dp.
 */
public final class CatalogDividerBand {
    private CatalogDividerBand() {}
    public static final int TOUCH_DP = 48;
    public static final int VISUAL_DP = 24;

    /** Offset of the catalog from the band's outer edge, given the catalog's own padding. */
    public static int catalogOffsetDp(int catalogPaddingDp) {
        if (catalogPaddingDp < 0) throw new IllegalArgumentException("Negative padding");
        return Math.max(VISUAL_DP, TOUCH_DP - catalogPaddingDp);
    }

    /** Touch area that lies over the catalog view. It is never more than its padding. */
    public static int overlapDp(int catalogPaddingDp) {
        return TOUCH_DP - catalogOffsetDp(catalogPaddingDp);
    }
}
