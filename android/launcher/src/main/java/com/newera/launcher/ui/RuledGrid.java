package com.newera.launcher.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.view.View;
import android.widget.GridView;

/** Apps in columns, with a fine line under every row from edge to edge. */
final class RuledGrid extends GridView {
    RuledGrid(Context context) {
        super(context);
        setStretchMode(STRETCH_COLUMN_WIDTH);
        setVerticalScrollBarEnabled(false);
        setDrawSelectorOnTop(true);
        setSelector(Ui.tileSelector(context));
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        for (int i = 0; i < getChildCount(); i++) {
            View tile = getChildAt(i);
            if (i == 0 || tile.getTop() != getChildAt(i - 1).getTop()) Ui.line(canvas, getContext(), 0, tile.getBottom(), getWidth(), false);
        }
    }
}
