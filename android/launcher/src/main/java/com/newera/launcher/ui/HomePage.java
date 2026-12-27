package com.newera.launcher.ui;

import android.content.Context;
import android.content.ComponentName;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.newera.launcher.R;
import com.newera.launcher.apps.AppEntry;
import com.newera.launcher.apps.IconCache;
import com.newera.launcher.core.CardGrid;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * The apps that the driver chose, up to six, on the whole screen. An empty place is not drawn: the cards that are
 * there share the space. The map comes first and the phone after it.
 */
public final class HomePage extends ViewGroup {
    public static final int MAP = 0, PHONE = 1, FIRST_FREE = 2;

    public interface Actions {
        void openCard(int card);
        void holdCard(int card);
    }

    /** The bar below keeps the same distance from the edges. */
    static final int MARGIN_DP = 16;
    private static final int GAP_DP = 12;
    private final AppCard[] cards = new AppCard[CardGrid.CARDS];
    private final List<AppCard> filled = new ArrayList<>();
    private final TextView hint;
    private CardGrid grid = CardGrid.measure(0, 0, 0, 0, 1);

    public HomePage(Context context, IconCache icons, Actions actions) {
        super(context);
        setBackgroundColor(Ui.palette().bg());
        for (int i = 0; i < cards.length; i++) {
            int card = i;
            cards[i] = new AppCard(context, icons, () -> actions.openCard(card), () -> actions.holdCard(card));
            cards[i].setVisibility(GONE);
            addView(cards[i]);
        }
        hint = Ui.text(context, context.getString(R.string.nl_home_empty), 22, false, R.color.nl_text_muted);
        hint.setGravity(Gravity.CENTER);
        hint.setMaxLines(3);
        hint.setVisibility(GONE);
        addView(hint);
    }

    /** One entry for each place, null for an empty one. */
    public void show(List<AppEntry> apps, boolean projectedPhone) {
        filled.clear();
        for (int i = 0; i < cards.length; i++) {
            boolean phone = i == PHONE && projectedPhone;
            boolean there = phone || apps.get(i) != null;
            if (there) {
                cards[i].bind(apps.get(i), phone);
                filled.add(cards[i]);
            }
            Ui.visible(cards[i], there);
        }
        Ui.visible(hint, filled.isEmpty());
        requestLayout();
    }

    /** Marks the cards of the apps that run in the car. */
    public void showOpen(Predicate<ComponentName> open) {
        for (AppCard card : filled) card.setOpen(card.app() != null && open.test(card.app().component));
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec), height = MeasureSpec.getSize(heightSpec);
        grid = CardGrid.measure(width, height, Ui.dp(getContext(), MARGIN_DP), Ui.dp(getContext(), GAP_DP), filled.size());
        for (int i = 0; i < filled.size(); i++) exactly(filled.get(i), grid.width(i), grid.height(i));
        exactly(hint, Math.min(width, Ui.dp(getContext(), 620)), height);
        setMeasuredDimension(width, height);
    }

    private static void exactly(View view, int width, int height) {
        view.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        for (int i = 0; i < filled.size(); i++)
            filled.get(i).layout(grid.x(i), grid.y(i), grid.x(i) + grid.width(i), grid.y(i) + grid.height(i));
        int side = (r - l - hint.getMeasuredWidth()) / 2;
        hint.layout(side, 0, side + hint.getMeasuredWidth(), b - t);
    }
}
