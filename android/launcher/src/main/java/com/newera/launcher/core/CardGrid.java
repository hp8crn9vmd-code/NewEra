package com.newera.launcher.core;

/**
 * The nine places of Home, three in a row and three rows. Every place has the same size and stays where it is, whatever
 * stands on it and whatever shape the screen has: the hand learns where an app is. At first the map is at the top left
 * with the phone below it, where a driver on the left reaches them first; the others follow in reading order.
 */
public record CardGrid(int cardWidth, int cardHeight, int left, int top, int gap) {
    public static final int COLUMNS = 3, ROWS = 3, CARDS = COLUMNS * ROWS;

    /** Pixels that cannot be shared go to the margin. */
    public static CardGrid measure(int width, int height, int margin, int gap) {
        int cardWidth = Math.max(0, (width - 2 * margin - (COLUMNS - 1) * gap) / COLUMNS);
        int cardHeight = Math.max(0, (height - 2 * margin - (ROWS - 1) * gap) / ROWS);
        return new CardGrid(cardWidth, cardHeight,
                (width - COLUMNS * cardWidth - (COLUMNS - 1) * gap) / 2,
                (height - ROWS * cardHeight - (ROWS - 1) * gap) / 2, gap);
    }

    public int x(int card) { return left + place(card) % COLUMNS * (cardWidth + gap); }
    public int y(int card) { return top + place(card) / COLUMNS * (cardHeight + gap); }

    /** Which card stands there. */
    public static int at(int place) {
        for (int card = 0; card < CARDS; card++) if (place(card) == place) return card;
        throw new IllegalArgumentException("No place " + place);
    }

    /** The card whose place is the nearest to this point. */
    public int near(float x, float y) {
        int column = (int) Math.floor((x - left + gap / 2f) / Math.max(1, cardWidth + gap));
        int row = (int) Math.floor((y - top + gap / 2f) / Math.max(1, cardHeight + gap));
        return at(Math.max(0, Math.min(ROWS - 1, row)) * COLUMNS + Math.max(0, Math.min(COLUMNS - 1, column)));
    }

    /** Where a card stands, in reading order. Up to 0.0.66 there were six; those six keep their places. */
    public static int place(int card) { return card == 0 ? 0 : card == 1 ? COLUMNS : card <= COLUMNS ? card - 1 : card; }
}
