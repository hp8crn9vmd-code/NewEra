package com.newera.launcher.core;

import com.headswap.desk.component.api.WorkspaceBounds;
import java.util.Arrays;

/** Validates host-observed coordinates independently, including parent/child scaling. */
public final class WorkspaceConfirmation {
    private WorkspaceConfirmation() {}

    public static int confirmedThickness(int edge, int requested, int localWidth, int localHeight,
            boolean split, int ratio, int[] dock, int[] content, int[] first, int[] second) {
        if (edge < 0 || edge > 3 || requested <= 0 || localWidth <= 0 || localHeight <= 0 ||
                !rect(dock) || !rect(content) || !rect(first) || (split ? !rect(second) : second != null)) return 0;
        long width = Math.max((long)dock[0]+dock[2], (long)content[0]+content[2]);
        long height = Math.max((long)dock[1]+dock[3], (long)content[1]+content[3]);
        if (width > 3840 || height > 2160 || width <= 0 || height <= 0) return 0;
        boolean vertical = edge == 2 || edge == 3;
        int thickness = vertical ? dock[2] : dock[3];
        int parentAxis = (int)(vertical ? width : height);
        int localAxis = vertical ? localWidth : localHeight;
        if (thickness <= 0 || thickness > parentAxis/5) return 0;
        // Host converts child to parent pixels by rounding down. Check the exact conversion.
        if ((long)requested*parentAxis/localAxis != thickness) return 0;
        WorkspaceBounds.Edge position = switch(edge) {
            case 0 -> WorkspaceBounds.Edge.BOTTOM; case 1 -> WorkspaceBounds.Edge.TOP;
            case 2 -> WorkspaceBounds.Edge.LEFT; default -> WorkspaceBounds.Edge.RIGHT;
        };
        var plan = WorkspaceBounds.measure((int)width,(int)height,position,thickness,thickness,ratio);
        if (plan == null || !Arrays.equals(dock, wire(plan.dock())) ||
                !Arrays.equals(content,wire(plan.content())) ||
                !Arrays.equals(first,wire(split ? plan.first() : plan.content())) ||
                (split && !Arrays.equals(second,wire(plan.second())))) return 0;
        return requested;
    }

    private static boolean rect(int[] a) {
        return a != null && a.length == 4 && a[0]>=0 && a[1]>=0 && a[2]>0 && a[3]>0;
    }
    private static int[] wire(WorkspaceBounds.Rect r) {
        return new int[]{r.left(),r.top(),r.width(),r.height()};
    }
}
