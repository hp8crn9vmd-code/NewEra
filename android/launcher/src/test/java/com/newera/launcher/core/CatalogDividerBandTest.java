package com.newera.launcher.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class CatalogDividerBandTest {
    @Test public void touchTargetMeetsGuidanceAndNeverCoversCatalogContent() {
        assertTrue(CatalogDividerBand.TOUCH_DP >= 48);
        for (int padding = 0; padding <= 64; padding++) {
            int offset = CatalogDividerBand.catalogOffsetDp(padding);
            assertTrue(offset >= CatalogDividerBand.VISUAL_DP);
            assertTrue(CatalogDividerBand.overlapDp(padding) <= padding);
            assertTrue(CatalogDividerBand.overlapDp(padding) >= 0);
        }
    }

    @Test public void theCurrentDrawerPaddingCostsEightDpOfCatalog() {
        assertEquals(32, CatalogDividerBand.catalogOffsetDp(16));
        assertEquals(16, CatalogDividerBand.overlapDp(16));
        assertEquals(8, CatalogDividerBand.catalogOffsetDp(16) - CatalogDividerBand.VISUAL_DP);
    }
}
