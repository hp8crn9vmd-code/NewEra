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

/** Chooses an app on the car screen, from the same list as on the page of all apps. */
public final class AppChooser {
    private AppChooser() {}

    /** @param empty offers to leave the place empty; the choice is then null */
    public static void show(Context context, IconCache icons, int title, List<AppEntry> apps, boolean empty, Consumer<AppEntry> chosen) {
        GridView grid = new RuledGrid(context);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(Ui.dp(context, AppTile.WIDTH_DP));
        grid.setPadding(0, Ui.dp(context, 12), 0, 0);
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
        if (empty) builder.setNeutralButton(R.string.nl_card_empty, (dialog, which) -> chosen.accept(null));
        AlertDialog dialog = builder.create();
        grid.setOnItemClickListener((parent, view, position, id) -> { dialog.dismiss(); chosen.accept(apps.get(position)); });
        dialog.show();
    }
}
