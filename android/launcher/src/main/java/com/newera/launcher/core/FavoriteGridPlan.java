package com.newera.launcher.core;

import java.util.List;

/** Immutable visual identity of the favorites grid, excluding irrelevant viewport changes. */
public record FavoriteGridPlan(int columns, int cellWidth, List<Entry> entries) {
    public record Entry(String component, String label) {}

    public FavoriteGridPlan {
        entries = List.copyOf(entries);
    }

    public static FavoriteGridPlan measure(int availableWidth, int minimumCellWidth, List<Entry> entries) {
        if (availableWidth <= 0 || entries.isEmpty())
            return new FavoriteGridPlan(1, 0, List.of());
        int columns = DashboardGeometry.columns(availableWidth, minimumCellWidth, Favorites.MAX);
        return new FavoriteGridPlan(columns, availableWidth / columns, entries);
    }
}
