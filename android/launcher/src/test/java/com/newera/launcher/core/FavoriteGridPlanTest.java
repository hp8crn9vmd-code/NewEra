package com.newera.launcher.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class FavoriteGridPlanTest {
    private static final FavoriteGridPlan.Entry MAP = new FavoriteGridPlan.Entry("maps/Main", "Maps");
    private static final FavoriteGridPlan.Entry MUSIC = new FavoriteGridPlan.Entry("music/Main", "Music");

    @Test public void repeatedRefreshAndEquivalentCellGeometryAreEqual() {
        var items = List.of(MAP, MUSIC);
        assertEquals(FavoriteGridPlan.measure(450, 112, items),
                FavoriteGridPlan.measure(451, 112, items));
    }

    @Test public void changedOrderLabelOrGeometryRequiresRedraw() {
        var items = List.of(MAP, MUSIC);
        var original = FavoriteGridPlan.measure(450, 112, items);
        assertNotEquals(original, FavoriteGridPlan.measure(450, 112, List.of(MUSIC, MAP)));
        assertNotEquals(original, FavoriteGridPlan.measure(450, 112,
                List.of(new FavoriteGridPlan.Entry("maps/Main", "Navigation"), MUSIC)));
        assertNotEquals(original, FavoriteGridPlan.measure(300, 112, items));
    }

    @Test public void zeroWidthAndEmptyFavoritesShareEmptyState() {
        assertEquals(FavoriteGridPlan.measure(0, 112, List.of(MAP)),
                FavoriteGridPlan.measure(450, 112, List.of()));
        assertEquals(0, FavoriteGridPlan.measure(0, 112, List.of(MAP)).cellWidth());
    }

    @Test public void planOwnsAnImmutableSnapshot() {
        var items = new ArrayList<>(List.of(MAP));
        var plan = FavoriteGridPlan.measure(500, 112, items);
        items.add(MUSIC);
        assertEquals(List.of(MAP), plan.entries());
    }
}
