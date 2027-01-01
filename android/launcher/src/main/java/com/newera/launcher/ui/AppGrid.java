package com.newera.launcher.ui;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.GridView;

import com.newera.launcher.apps.AppEntry;
import com.newera.launcher.apps.IconCache;
import com.newera.launcher.core.TileGrid;

import java.util.List;
import java.util.function.Consumer;

/** The apps in whole rows. A page never starts or ends in the middle of a tile. */
final class AppGrid extends GridView {
    private final IconCache icons;
    private final Tiles tiles = new Tiles();
    private TileGrid size;
    private int width, fullHeight;

    AppGrid(Context context, IconCache icons, Consumer<AppEntry> open, java.util.function.BiConsumer<AppEntry, View> hold) {
        super(context);
        this.icons = icons;
        size = AppTile.grid(context, 1, 1);
        setAdapter(tiles);
        int gap = Ui.dp(context, AppTile.GAP_DP);
        setVerticalSpacing(gap);
        setHorizontalSpacing(gap);
        setClipToPadding(false);
        Ui.thinScrollBar(this, Ui.palette());
        setSelector(Ui.tileSelector(context));
        setOnItemClickListener((parent, view, position, id) -> open.accept(tiles.getItem(position)));
        setOnItemLongClickListener((parent, view, position, id) -> { hold.accept(tiles.getItem(position), view); return true; });
        setOnScrollListener(new OnScrollListener() {
            @Override public void onScroll(AbsListView view, int first, int count, int total) { }
            @Override public void onScrollStateChanged(AbsListView view, int state) {
                if (state == SCROLL_STATE_IDLE) post(AppGrid.this::settleOnRow);
            }
        });
    }

    void show(List<AppEntry> apps) {
        tiles.items = apps;
        tiles.notifyDataSetChanged();
    }

    /** The columns are known before the grid measures its tiles. Later it would keep tiles of the old width. */
    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int inside = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
        int height = MeasureSpec.getSize(heightSpec) - getPaddingTop() - getPaddingBottom();
        // The keyboard makes the page lower for a moment. The tiles keep their size below it.
        if (inside != width) fullHeight = 0;
        width = inside;
        fullHeight = Math.max(fullHeight, height);
        if (inside > 0 && fullHeight > 0) {
            TileGrid next = AppTile.grid(getContext(), inside, fullHeight);
            if (!next.equals(size)) {
                size = next;
                for (int i = 0; i < getChildCount(); i++) tiles.size((AppTile) getChildAt(i), getFirstVisiblePosition() + i);
            }
            setNumColumns(size.columns());
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    private void settleOnRow() {
        View first = getChildAt(0);
        if (first == null || !isShown() || !canScrollVertically(1)) return;
        int distance = TileGrid.rowSnap(first.getTop() - getPaddingTop(), first.getHeight(), getVerticalSpacing());
        if (distance != 0) smoothScrollBy(distance, Ui.motionReduced() ? 0 : 180);
    }

    private final class Tiles extends BaseAdapter {
        List<AppEntry> items = List.of();
        @Override public int getCount() { return items.size(); }
        @Override public AppEntry getItem(int position) { return items.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override public View getView(int position, View convertView, ViewGroup parent) {
            AppEntry app = getItem(position);
            AppTile tile = convertView instanceof AppTile old ? old : new AppTile(getContext(), icons, app);
            if (tile.entry != app) tile.bind(app);
            size(tile, position);
            return tile;
        }

        void size(AppTile tile, int position) {
            tile.size(size);
            tile.lines(rowLines(position, tile));
        }

        /** Without a long name in it a row stands in the middle of its tiles, and not above an empty line. */
        private int rowLines(int position, AppTile tile) {
            int columns = Math.max(1, size.columns()), first = position / columns * columns;
            int room = (width - (columns - 1) * getHorizontalSpacing()) / columns;
            for (int i = first; i < Math.min(first + columns, items.size()); i++)
                if (tile.needsTwoLines(items.get(i).label, room)) return 2;
            return 1;
        }
    }
}
