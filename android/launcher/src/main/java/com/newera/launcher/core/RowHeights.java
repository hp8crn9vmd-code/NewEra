package com.newera.launcher.core;

/** Shares the height of a page between its rows by weight, but never gives a row less than it needs. */
public final class RowHeights {
    private RowHeights() {}

    /** Without enough room every row gets what it needs, and the page scrolls. */
    public static int[] share(int[] needs, int[] weights, int available) {
        int[] heights = needs.clone();
        boolean[] settled = new boolean[needs.length];
        while (true) {
            long left = available, weight = 0;
            for (int i = 0; i < needs.length; i++) if (settled[i]) left -= needs[i]; else weight += weights[i];
            if (weight == 0) return heights;
            boolean again = false;
            for (int i = 0; i < needs.length; i++) if (!settled[i] && left * weights[i] / weight < needs[i]) again = settled[i] = true;
            if (again) continue;
            int last = -1;
            long given = 0;
            for (int i = 0; i < needs.length; i++) if (!settled[i]) {
                given += heights[i] = (int) (left * weights[i] / weight);
                last = i;
            }
            heights[last] += (int) (left - given);
            return heights;
        }
    }
}
