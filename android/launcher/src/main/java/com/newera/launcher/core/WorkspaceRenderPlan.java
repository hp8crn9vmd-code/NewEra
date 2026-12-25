package com.newera.launcher.core;

import java.util.Objects;

/**
 * Local view composition only. A catalog rectangle must come from confirmed host geometry.
 * This plan never claims that an application task has been placed or rendered.
 */
public record WorkspaceRenderPlan(Kind kind, CatalogConfirmation.Applied catalog) {
    public enum Kind { MAIN_ONLY, CATALOG }

    public WorkspaceRenderPlan {
        Objects.requireNonNull(kind);
        if ((kind == Kind.CATALOG) != (catalog != null))
            throw new IllegalArgumentException("Catalog bounds must match composition");
        if (catalog != null && (catalog.left() < 0 || catalog.top() < 0
                || catalog.width() <= 0 || catalog.height() <= 0))
            throw new IllegalArgumentException("Invalid confirmed catalog bounds");
    }

    public static WorkspaceRenderPlan measure(CatalogConfirmation.Applied confirmedCatalog) {
        return new WorkspaceRenderPlan(confirmedCatalog == null ? Kind.MAIN_ONLY : Kind.CATALOG, confirmedCatalog);
    }
}
