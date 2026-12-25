package com.headswap.desk.component.api;

/** Shared geometry for a negotiated app + catalog workspace.
 * Coordinates are within the content rectangle left after the dock is reserved. */
public final class CatalogWorkspace {
    private CatalogWorkspace() {}
    public static final int MIN_RATIO = 250, MAX_RATIO = 750;

    public record Plan(WorkspaceBounds.Rect app, WorkspaceBounds.Rect catalog, boolean horizontal, int ratio) {}

    public static Plan measure(WorkspaceBounds.Rect content, int requestedRatio, boolean catalogFirst,
                               int minimumAppPx, int minimumCatalogPx) {
        if (content == null || content.left() < 0 || content.top() < 0 ||
                content.width() <= 0 || content.height() <= 0 ||
                (long)content.left()+content.width()>Integer.MAX_VALUE ||
                (long)content.top()+content.height()>Integer.MAX_VALUE ||
                minimumAppPx <= 0 || minimumCatalogPx <= 0) return null;
        boolean horizontal = content.width() >= content.height();
        int axis = horizontal ? content.width() : content.height();
        if ((long)minimumAppPx + minimumCatalogPx > axis) return null;
        int requested = Math.max(MIN_RATIO, Math.min(MAX_RATIO, requestedRatio));
        int lower = Math.max(minimumAppPx, (int)(((long)axis*MIN_RATIO+999)/1000));
        int upper = Math.min(axis-minimumCatalogPx, (int)((long)axis*MAX_RATIO/1000));
        if (lower > upper) return null;
        int appSize = Math.max(lower, Math.min(upper, (int)((long)axis*requested/1000)));
        int catalogSize = axis-appSize;
        int x=content.left(),y=content.top(),w=content.width(),h=content.height();
        WorkspaceBounds.Rect app, catalog;
        if (horizontal) {
            app=new WorkspaceBounds.Rect(x+(catalogFirst?catalogSize:0),y,appSize,h);
            catalog=new WorkspaceBounds.Rect(x+(catalogFirst?0:appSize),y,catalogSize,h);
        } else {
            app=new WorkspaceBounds.Rect(x,y+(catalogFirst?catalogSize:0),w,appSize);
            catalog=new WorkspaceBounds.Rect(x,y+(catalogFirst?0:appSize),w,catalogSize);
        }
        return new Plan(app,catalog,horizontal,(int)(((long)appSize*1000+axis/2)/axis));
    }
}
