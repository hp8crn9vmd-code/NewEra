package com.newera.launcher.ui;

import android.content.Context;
import android.view.ViewGroup;

import com.newera.launcher.R;
import com.newera.launcher.apps.AppEntry;
import com.newera.launcher.apps.IconCache;
import com.newera.launcher.core.CardGrid;

import java.util.List;

/** Six apps in six equal cards: the map, the phone below it, and four that the user chooses. Nothing else. */
public final class HomePage extends ViewGroup {
    public static final int MAP = 0, PHONE = 1, FIRST_FREE = 2;

    public interface Actions {
        void openCard(int card);
        void changeCard(int card);
    }

    /** The bar below keeps the same distance from the edges. */
    static final int MARGIN_DP = 16;
    private static final int GAP_DP = 12;
    private final AppCard[] cards = new AppCard[CardGrid.CARDS];
    private CardGrid grid = CardGrid.measure(0, 0, 0, 0);

    public HomePage(Context context, IconCache icons, Actions actions) {
        super(context);
        setBackgroundColor(Ui.palette().bg());
        for (int i = 0; i < cards.length; i++) {
            int card = i;
            cards[i] = new AppCard(context, icons,
                    i == MAP ? R.string.nl_card_choose_map : i == PHONE ? R.string.nl_card_choose_phone : R.string.nl_card_add,
                    i == MAP ? R.drawable.nl_map : i == PHONE ? R.drawable.nl_phone : R.drawable.nl_plus,
                    i < FIRST_FREE, () -> actions.openCard(card), () -> actions.changeCard(card));
            cards[i].bind(null, i == PHONE);
            addView(cards[i]);
        }
    }

    /** One entry for each card, null for an empty one. */
    public void show(List<AppEntry> apps, boolean projectedPhone) {
        for (int i = 0; i < cards.length; i++) cards[i].bind(apps.get(i), i == PHONE && projectedPhone);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec), height = MeasureSpec.getSize(heightSpec);
        grid = CardGrid.measure(width, height, Ui.dp(getContext(), MARGIN_DP), Ui.dp(getContext(), GAP_DP));
        int cardWidth = MeasureSpec.makeMeasureSpec(grid.cardWidth(), MeasureSpec.EXACTLY);
        int cardHeight = MeasureSpec.makeMeasureSpec(grid.cardHeight(), MeasureSpec.EXACTLY);
        for (AppCard card : cards) card.measure(cardWidth, cardHeight);
        setMeasuredDimension(width, height);
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        for (int i = 0; i < cards.length; i++)
            cards[i].layout(grid.x(i), grid.y(i), grid.x(i) + grid.cardWidth(), grid.y(i) + grid.cardHeight());
    }
}
