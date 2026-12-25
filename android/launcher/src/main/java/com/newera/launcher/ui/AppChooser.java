package com.newera.launcher.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.GridView;

import com.newera.launcher.R;
import com.newera.launcher.apps.AppEntry;
import com.newera.launcher.apps.IconCache;

import java.util.List;
import java.util.function.Consumer;

/** Chooses an app on the car screen by its icon, at the size of the app list. */
final class AppChooser {
    private AppChooser() {}

    /** @param none offers to have no app for this; the choice is then null */
    static void show(Context context, IconCache icons, int title, List<AppEntry> apps, boolean none, Consumer<AppEntry> chosen) {
        GridView grid = new GridView(context);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(Ui.dp(context, 128));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setSelector(new android.graphics.drawable.ColorDrawable(0));
        int pad = Ui.dp(context, 12);
        grid.setPadding(pad, pad, pad, 0);
        grid.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return apps.size(); }
            @Override public AppEntry getItem(int position) { return apps.get(position); }
            @Override public long getItemId(int position) { return position; }
            @Override public View getView(int position, View reused, ViewGroup parent) {
                if (!(reused instanceof AppTile tile)) return new AppTile(context, icons, getItem(position));
                tile.bind(getItem(position));
                return tile;
            }
        });
        AlertDialog.Builder builder = new AlertDialog.Builder(context).setTitle(title).setView(grid)
                .setNegativeButton(R.string.nl_action_cancel, null);
        if (none) builder.setNeutralButton(R.string.nl_settings_none, (dialog, which) -> chosen.accept(null));
        AlertDialog dialog = builder.create();
        grid.setOnItemClickListener((parent, view, position, id) -> { dialog.dismiss(); chosen.accept(apps.get(position)); });
        dialog.show();
    }
}
