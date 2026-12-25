package com.newera.launcher.core;

import java.util.Objects;

/**
 * Local view composition only. A catalog rectangle must come from confirmed host geometry.
 * This plan never claims that an application task has been placed or rendered.
 */
public record WorkspaceRenderPlan(Kind kind, CatalogConfirmation.Applied catalog) {
    public enum Kind { MAIN_ONLY, MUSIC_LEFT, MUSIC_RIGHT, CATALOG }

    public WorkspaceRenderPlan {
        Objects.requireNonNull(kind);
        if ((kind == Kind.CATALOG) != (catalog != null))
            throw new IllegalArgumentException("Catalog bounds must match composition");
        if (catalog != null && (catalog.left() < 0 || catalog.top() < 0
                || catalog.width() <= 0 || catalog.height() <= 0))
            throw new IllegalArgumentException("Invalid confirmed catalog bounds");
    }

    public static WorkspaceRenderPlan measure(boolean viewportMusic, boolean splitRequested,
                                               boolean musicRight, CatalogConfirmation.Applied confirmedCatalog) {
        if (confirmedCatalog != null) return new WorkspaceRenderPlan(Kind.CATALOG, confirmedCatalog);
        if (viewportMusic && !splitRequested)
            return new WorkspaceRenderPlan(musicRight ? Kind.MUSIC_RIGHT : Kind.MUSIC_LEFT, null);
        return new WorkspaceRenderPlan(Kind.MAIN_ONLY, null);
    }

    public boolean music() { return kind == Kind.MUSIC_LEFT || kind == Kind.MUSIC_RIGHT; }
}
