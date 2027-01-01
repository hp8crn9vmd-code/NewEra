package com.newera.launcher.ui;

import android.content.ComponentName;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

import com.newera.launcher.apps.AppEntry;
import com.newera.launcher.apps.IconCache;
import com.newera.launcher.core.CardGrid;

import java.util.List;
import java.util.function.Predicate;

/**
 * Nine places for the apps that the driver chose, all of one size. The map comes first with the phone below it. A place
 * without an app stays and offers to put one there, so that no card ever moves or changes its size.
 */
public final class HomePage extends ViewGroup {
    public static final int MAP = 0, PHONE = 1, FIRST_FREE = 2;

    public interface Actions {
        void openCard(int card);
        void holdCard(int card);
        /** The driver wants an app at this free place. */
        void fillCard(int card);
    }

    /** The bar below keeps the same distance from the edges. */
    static final int MARGIN_DP = 16;
    private static final int GAP_DP = 12;
    private final AppCard[] cards = new AppCard[CardGrid.CARDS];
    private final FreePlace[] free = new FreePlace[CardGrid.CARDS];
    private CardGrid grid = CardGrid.measure(0, 0, 0, 0);

    public HomePage(Context context, IconCache icons, Actions actions) {
        super(context);
        setBackgroundColor(Ui.palette().bg());
        View[] inOrder = new View[CardGrid.CARDS];
        for (int i = 0; i < cards.length; i++) {
            int card = i;
            cards[i] = new AppCard(context, icons, () -> actions.openCard(card), () -> actions.holdCard(card));
            free[i] = new FreePlace(context, () -> actions.fillCard(card));
            // Nothing is shown until it is known which places are free.
            cards[i].setVisibility(GONE);
            free[i].setVisibility(GONE);
            inOrder[CardGrid.place(i)] = cards[i];
        }
        // The knob and a screen reader go from place to place as the eye does.
        for (View card : inOrder) {
            addView(card);
            addView(free[java.util.Arrays.asList(cards).indexOf(card)]);
        }
    }

    /** One entry for each place, null for a free one. */
    public void show(List<AppEntry> apps, boolean projectedPhone) {
        for (int i = 0; i < cards.length; i++) {
            boolean phone = i == PHONE && projectedPhone;
            boolean there = phone || apps.get(i) != null;
            if (there) cards[i].bind(apps.get(i), phone);
            Ui.visible(cards[i], there);
            Ui.visible(free[i], !there);
        }
    }

    /** Marks the cards of the apps that run in the car. */
    public void showOpen(Predicate<ComponentName> open, boolean projectedPhone) {
        for (AppCard card : cards) card.setOpen(card.isPhone() ? projectedPhone : card.app() != null && open.test(card.app().component));
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec), height = MeasureSpec.getSize(heightSpec);
        grid = CardGrid.measure(width, height, Ui.dp(getContext(), MARGIN_DP), Ui.dp(getContext(), GAP_DP));
        int cardWidth = MeasureSpec.makeMeasureSpec(grid.cardWidth(), MeasureSpec.EXACTLY);
        int cardHeight = MeasureSpec.makeMeasureSpec(grid.cardHeight(), MeasureSpec.EXACTLY);
        for (int i = 0; i < getChildCount(); i++) if (getChildAt(i).getVisibility() != GONE) getChildAt(i).measure(cardWidth, cardHeight);
        setMeasuredDimension(width, height);
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        for (int i = 0; i < cards.length; i++) for (View view : new View[]{cards[i], free[i]}) if (view.getVisibility() != GONE)
            view.layout(grid.x(i), grid.y(i), grid.x(i) + grid.cardWidth(), grid.y(i) + grid.cardHeight());
    }
}
