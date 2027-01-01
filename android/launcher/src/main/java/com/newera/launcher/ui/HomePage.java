package com.newera.launcher.ui;

import android.content.ComponentName;
import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.newera.launcher.R;
import com.newera.launcher.apps.AppEntry;
import com.newera.launcher.apps.IconCache;
import com.newera.launcher.core.CardGrid;

import java.util.List;
import java.util.function.Predicate;

/**
 * Nine places for the apps that the driver chose, all of one size. A place without an app is empty ground: an app comes
 * here when it is held on the page with all apps, or carried over from there. While the driver carries or moves one, the
 * free places show where it can go.
 */
public final class HomePage extends ViewGroup {
    public static final int MAP = 0, PHONE = 1, FIRST_FREE = 2;

    public interface Actions {
        void openCard(int card);
        void holdCard(int card, View view);
        /** The driver has chosen another place for this card. What stands there changes places with it. */
        void moveCard(int card, int to);
    }

    /** The bar below keeps the same distance from the edges. */
    static final int MARGIN_DP = 16;
    private static final int GAP_DP = 12;
    private final IconCache icons;
    private final AppCard[] cards = new AppCard[CardGrid.CARDS];
    private final FreePlace[] free = new FreePlace[CardGrid.CARDS];
    /** Only while no app stands here at all. */
    private final TextView hint;
    private final boolean[] taken = new boolean[CardGrid.CARDS];
    private int moving = -1;
    /** The driver carries an app: its own card, or -1 for one from the list, and the place below the finger. */
    private boolean carrying;
    private int carried = -1, aimed = -1;
    private CardGrid grid = CardGrid.measure(0, 0, 0, 0);

    public HomePage(Context context, IconCache icons, Actions actions) {
        super(context);
        this.icons = icons;
        setBackgroundColor(Ui.palette().bg());
        View[] inOrder = new View[CardGrid.CARDS];
        for (int i = 0; i < cards.length; i++) {
            int card = i;
            cards[i] = new AppCard(context, icons, () -> { if (moving < 0) actions.openCard(card); else moveTo(actions, card); },
                    () -> { if (moving < 0) actions.holdCard(card, cards[card]); else moveTo(actions, card); });
            free[i] = new FreePlace(context, () -> moveTo(actions, card));
            // Nothing is shown until it is known which places are free.
            cards[i].setVisibility(GONE);
            free[i].setVisibility(GONE);
            inOrder[CardGrid.place(i)] = cards[i];
        }
        hint = Ui.text(context, context.getString(R.string.nl_home_empty), 22, false, R.color.nl_text_muted);
        hint.setGravity(Gravity.CENTER);
        hint.setVisibility(GONE);
        addView(hint);
        // The knob and a screen reader go from place to place as the eye does.
        for (View card : inOrder) {
            addView(card);
            addView(free[java.util.Arrays.asList(cards).indexOf(card)]);
        }
    }

    /** One entry for each place, null for a free one. */
    public void show(List<AppEntry> apps) {
        for (int i = 0; i < cards.length; i++) {
            taken[i] = apps.get(i) != null;
            if (taken[i]) cards[i].bind(apps.get(i));
        }
        if (moving >= 0 && !taken[moving]) moving = -1;
        Ui.visible(hint, apps.stream().allMatch(java.util.Objects::isNull));
        paint();
    }

    /** The next tap on a place puts this card there. A tap on the card itself leaves it where it is. */
    public void move(int card) {
        if (moving == card || card >= 0 && !taken[card]) return;
        moving = card;
        paint();
    }

    /** Returns true if a card was waiting for its new place. */
    public boolean stopMoving() {
        boolean was = moving >= 0;
        move(-1);
        return was;
    }

    private void moveTo(Actions actions, int place) {
        int card = moving;
        stopMoving();
        if (card >= 0 && card != place) actions.moveCard(card, place);
    }

    int cardWidth() { return grid.cardWidth(); }
    int cardHeight() { return grid.cardHeight(); }
    int near(float x, float y) { return grid.near(x, y); }

    /** The same card once more, to follow the finger. */
    View copy(AppEntry app) {
        AppCard card = new AppCard(getContext(), icons, () -> {}, () -> {});
        card.bind(app);
        return card;
    }

    /** All free places show, and the card of this app leaves its own. */
    void carry(AppEntry app) {
        carrying = true;
        carried = aimed = -1;
        for (int i = 0; i < cards.length; i++) if (taken[i] && cards[i].app().key.equals(app.key)) carried = i;
        paint();
    }

    void aim(int place) {
        if (aimed == place) return;
        aimed = place;
        paint();
    }

    void endCarry() {
        carrying = false;
        carried = aimed = -1;
        paint();
    }

    private void paint() {
        boolean places = moving >= 0 || carrying;
        for (int i = 0; i < cards.length; i++) {
            boolean here = taken[i] && i != carried;
            Ui.visible(cards[i], here);
            Ui.visible(free[i], !here && places);
            cards[i].setMoving(i == moving, here && i == aimed);
            free[i].setSelected(i == aimed);
        }
    }

    /** Marks the cards of the apps that run in the car. */
    public void showOpen(Predicate<ComponentName> open) {
        for (AppCard card : cards) card.setOpen(card.app() != null && open.test(card.app().component));
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec), height = MeasureSpec.getSize(heightSpec);
        grid = CardGrid.measure(width, height, Ui.dp(getContext(), MARGIN_DP), Ui.dp(getContext(), GAP_DP));
        int cardWidth = MeasureSpec.makeMeasureSpec(grid.cardWidth(), MeasureSpec.EXACTLY);
        int cardHeight = MeasureSpec.makeMeasureSpec(grid.cardHeight(), MeasureSpec.EXACTLY);
        for (int i = 0; i < cards.length; i++) for (View view : new View[]{cards[i], free[i]}) if (view.getVisibility() != GONE)
            view.measure(cardWidth, cardHeight);
        if (hint.getVisibility() != GONE) hint.measure(MeasureSpec.makeMeasureSpec(width * 3 / 4, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST));
        setMeasuredDimension(width, height);
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int left = (r - l - hint.getMeasuredWidth()) / 2, top = (b - t - hint.getMeasuredHeight()) / 2;
        hint.layout(left, top, left + hint.getMeasuredWidth(), top + hint.getMeasuredHeight());
        for (int i = 0; i < cards.length; i++) for (View view : new View[]{cards[i], free[i]}) if (view.getVisibility() != GONE)
            view.layout(grid.x(i), grid.y(i), grid.x(i) + grid.cardWidth(), grid.y(i) + grid.cardHeight());
    }
}
