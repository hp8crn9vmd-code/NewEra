package com.newera.launcher.ui;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

import com.newera.launcher.core.RowHeights;

/** Rows below each other that fill the page together ({@link RowHeights}). */
final class PageRows extends ViewGroup {
    private int[] weights = {};

    PageRows(Context context) { super(context); }

    void add(View row, int weight) {
        weights = java.util.Arrays.copyOf(weights, weights.length + 1);
        weights[weights.length - 1] = weight;
        addView(row);
    }

    @Override public void onViewRemoved(View child) {
        super.onViewRemoved(child);
        if (getChildCount() == 0) weights = new int[0];
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec), exactly = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY);
        int[] heights = new int[getChildCount()];
        int needed = 0;
        for (int i = 0; i < heights.length; i++) {
            getChildAt(i).measure(exactly, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            needed += heights[i] = getChildAt(i).getMeasuredHeight();
        }
        if (MeasureSpec.getMode(heightSpec) != MeasureSpec.UNSPECIFIED && MeasureSpec.getSize(heightSpec) > needed)
            heights = RowHeights.share(heights, weights, needed = MeasureSpec.getSize(heightSpec));
        for (int i = 0; i < heights.length; i++)
            getChildAt(i).measure(exactly, MeasureSpec.makeMeasureSpec(heights[i], MeasureSpec.EXACTLY));
        setMeasuredDimension(width, needed);
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int top = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View row = getChildAt(i);
            row.layout(0, top, row.getMeasuredWidth(), top + row.getMeasuredHeight());
            top += row.getMeasuredHeight();
        }
    }
}
