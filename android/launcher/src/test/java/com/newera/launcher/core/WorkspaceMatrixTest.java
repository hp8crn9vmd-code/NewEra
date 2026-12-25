package com.newera.launcher.core;

import com.headswap.desk.component.api.WorkspaceBounds;
import com.headswap.desk.component.api.WorkspaceBounds.Edge;
import com.headswap.desk.component.api.WorkspaceBounds.Rect;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Every dock edge, landscape and portrait projections, parent/child scaling and a
 * 101-step ratio sweep (250..750) through the exact shared SDK geometry and the launcher's
 * independent confirmation of host-observed bounds. This is geometry evidence, not a runtime run.
 */
public class WorkspaceMatrixTest {
    /** Owned projections the host accepts (desktop policy: long 640..1920, short 480..1080, any orientation). */
    private static final int[][] PROJECTIONS = {
        {1280, 720}, {1920, 1080}, {800, 480}, {640, 480}, {1024, 600},
        {720, 1280}, {1080, 1920}, {480, 800}, {600, 1024}, {1080, 1080}};
    /**
     * Launcher-local size relative to the parent projection. 4/3 and 5/3 leave a remainder in the
     * host's child-to-parent conversion, so rounding down is actually exercised.
     */
    private static final int[][] SCALES = {{1, 1}, {2, 1}, {3, 2}, {4, 3}, {5, 3}};
    private static final Edge[] EDGES = {Edge.BOTTOM, Edge.TOP, Edge.LEFT, Edge.RIGHT};

    private static int[] wire(Rect r) { return new int[]{r.left(), r.top(), r.width(), r.height()}; }
    private static long area(Rect r) { return (long) r.width() * r.height(); }
    private static boolean inside(Rect in, Rect out) {
        return in.left() >= out.left() && in.top() >= out.top()
            && in.left() + in.width() <= out.left() + out.width()
            && in.top() + in.height() <= out.top() + out.height();
    }
    private static boolean disjoint(Rect a, Rect b) {
        return a.left() + a.width() <= b.left() || b.left() + b.width() <= a.left()
            || a.top() + a.height() <= b.top() || b.top() + b.height() <= a.top();
    }

    @Test public void everyEdgeProjectionScaleAndRatioTilesTheScreenAndIsConfirmed() {
        int layouts = 0;
        for (int[] p : PROJECTIONS) for (int[] s : SCALES) for (int e = 0; e < 4; e++) {
            int width = p[0], height = p[1];
            int localWidth = width * s[0] / s[1], localHeight = height * s[0] / s[1];
            boolean vertical = e >= 2;
            int localAxis = vertical ? localWidth : localHeight, parentAxis = vertical ? width : height;
            // A 56 dp dock at density 1.5, as the launcher requests in local pixels.
            int requested = 84;
            int thickness = (int) ((long) requested * parentAxis / localAxis);   // Host conversion, rounding down.
            assertTrue(thickness <= parentAxis / 5);
            int previousFirst = -1;
            for (int ratio = WorkspaceBounds.MIN_RATIO; ratio <= WorkspaceBounds.MAX_RATIO; ratio += 5) {
                String at = width + "x" + height + " scale " + s[0] + "/" + s[1] + " edge " + e + " ratio " + ratio;
                var plan = WorkspaceBounds.measure(width, height, EDGES[e], thickness, thickness, ratio);
                assertNotNull(at, plan);
                Rect screen = new Rect(0, 0, width, height);
                assertTrue(at, inside(plan.dock(), screen) && inside(plan.content(), screen));
                assertTrue(at, disjoint(plan.dock(), plan.content()));
                assertEquals(at, area(screen), area(plan.dock()) + area(plan.content()));
                assertEquals(at, thickness, vertical ? plan.dock().width() : plan.dock().height());
                // Split panes tile the content, each at least the shared minimum.
                assertTrue(at, inside(plan.first(), plan.content()) && inside(plan.second(), plan.content()));
                assertTrue(at, disjoint(plan.first(), plan.second()));
                assertEquals(at, area(plan.content()), area(plan.first()) + area(plan.second()));
                int first = plan.horizontal() ? plan.first().width() : plan.first().height();
                int second = plan.horizontal() ? plan.second().width() : plan.second().height();
                assertTrue(at, first >= WorkspaceBounds.MIN_PANE && second >= WorkspaceBounds.MIN_PANE);
                assertTrue(at + ": divider moves monotonically", first >= previousFirst);
                previousFirst = first;
                // The launcher confirms exactly what the host would report, single and split.
                assertEquals(at, requested, WorkspaceConfirmation.confirmedThickness(e, requested, localWidth, localHeight,
                    false, ratio, wire(plan.dock()), wire(plan.content()), wire(plan.content()), null));
                assertEquals(at, requested, WorkspaceConfirmation.confirmedThickness(e, requested, localWidth, localHeight,
                    true, ratio, wire(plan.dock()), wire(plan.content()), wire(plan.first()), wire(plan.second())));
                layouts++;
            }
        }
        assertEquals(PROJECTIONS.length * SCALES.length * 4 * 101, layouts);
    }

    @Test public void anyOnePixelDisagreementWithTheHostIsRejected() {
        for (int[] p : PROJECTIONS) for (int e = 0; e < 4; e++) {
            int width = p[0], height = p[1], thickness = (e >= 2 ? width : height) / 10;
            var plan = WorkspaceBounds.measure(width, height, EDGES[e], thickness, thickness, 500);
            int[] dock = wire(plan.dock()), content = wire(plan.content()), first = wire(plan.first()), second = wire(plan.second());
            String at = width + "x" + height + " edge " + e;
            assertEquals(at, thickness, WorkspaceConfirmation.confirmedThickness(e, thickness, width, height, true, 500,
                dock, content, first, second));
            for (int field = 0; field < 4; field++) {
                int[] moved = second.clone();
                moved[field] += field < 2 ? 1 : -1;
                assertEquals(at + " second[" + field + "]", 0, WorkspaceConfirmation.confirmedThickness(e, thickness, width, height,
                    true, 500, dock, content, first, moved));
            }
            // Bounds observed for another edge or another ratio are not this request's workspace.
            int otherEdge = (e + 1) % 4;
            assertEquals(at, 0, WorkspaceConfirmation.confirmedThickness(otherEdge, thickness, width, height, true, 500,
                dock, content, first, second));
            assertEquals(at, 0, WorkspaceConfirmation.confirmedThickness(e, thickness, width, height, true, 600,
                dock, content, first, second));
        }
    }

    @Test public void edgeAndOrientationTransitionsKeepTheRequestedRatio() {
        int transitions = 0;
        for (int[] p : PROJECTIONS) for (int ratio = 250; ratio <= 750; ratio += 125) {
            int[][] orientations = {{p[0], p[1]}, {p[1], p[0]}};   // Rotation swaps the projection.
            for (int[] from : orientations) for (int[] to : orientations) for (int a = 0; a < 4; a++) for (int b = 0; b < 4; b++) {
                var before = WorkspaceBounds.measure(from[0], from[1], EDGES[a], 72, 72, ratio);
                var after = WorkspaceBounds.measure(to[0], to[1], EDGES[b], 72, 72, ratio);
                assertNotNull(before);
                assertNotNull(after);
                double share = share(after);
                // The divider lands on the same requested share, within one pixel of rounding.
                int axis = after.horizontal() ? after.content().width() : after.content().height();
                assertEquals(ratio / 1000.0, share, 1.0 / axis + 1e-9);
                transitions++;
            }
        }
        assertEquals(PROJECTIONS.length * 5 * 2 * 2 * 4 * 4, transitions);
    }

    private static double share(WorkspaceBounds.Layout layout) {
        int axis = layout.horizontal() ? layout.content().width() : layout.content().height();
        int first = layout.horizontal() ? layout.first().width() : layout.first().height();
        return (double) first / axis;
    }

    @Test public void appAndCatalogTileTheContentOnEveryEdgeAndSide() {
        for (int[] p : PROJECTIONS) for (int e = 0; e < 4; e++) for (boolean catalogFirst : new boolean[]{false, true}) {
            var plan = WorkspaceBounds.measure(p[0], p[1], EDGES[e], 72, 72, 500);
            int previousApp = -1;
            for (int ratio = CatalogWorkspace.MIN_RATIO; ratio <= CatalogWorkspace.MAX_RATIO; ratio += 5) {
                String at = p[0] + "x" + p[1] + " edge " + e + " catalogFirst " + catalogFirst + " ratio " + ratio;
                var c = CatalogWorkspace.measure(plan.content(), ratio, catalogFirst, 128, 128);
                assertNotNull(at, c);
                assertTrue(at, inside(c.app(), plan.content()) && inside(c.catalog(), plan.content()));
                assertTrue(at, disjoint(c.app(), c.catalog()));
                assertEquals(at, area(plan.content()), area(c.app()) + area(c.catalog()));
                int app = c.horizontal() ? c.app().width() : c.app().height();
                assertTrue(at, app >= previousApp);
                previousApp = app;
                boolean appLeads = c.horizontal() ? c.app().left() < c.catalog().left() : c.app().top() < c.catalog().top();
                assertEquals(at, !catalogFirst, appLeads);
                // The reported ratio is recomputed from whole pixels: within one pixel of the request,
                // unless the 128 px minimum of either side clamped the divider.
                int axis = c.horizontal() ? plan.content().width() : plan.content().height();
                boolean clamped = app == 128 || axis - app == 128;
                assertTrue(at + " reported " + c.ratio(), clamped || Math.abs(c.ratio() - ratio) <= 1000.0 / axis + 0.5);
            }
        }
    }
}
