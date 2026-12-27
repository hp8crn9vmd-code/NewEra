package com.newera.launcher.core;

/**
 * The cards of Home share the whole screen, whatever their number. The first card is at the top left with the second
 * below it, where a driver on the left reaches them first; the others follow in reading order. An odd number would
 * leave a hole, so the first card then takes two places. All other cards have the same size.
 */
public record CardGrid(int cards, int columns, int rows, int cardWidth, int cardHeight, int left, int top, int gap,
                       boolean upright) {
    /** More would be smaller than a driver can hit without aiming. */
    public static final int CARDS = 6;

    /** Pixels that cannot be shared go to the margin. */
    public static CardGrid measure(int width, int height, int margin, int gap, int cards) {
        int count = Math.max(1, Math.min(CARDS, cards));
        boolean upright = width < height;
        int places = count == 1 ? 1 : count + count % 2;
        int lines = places <= 2 ? 1 : 2;
        int columns = upright ? lines : places / lines, rows = upright ? places / lines : lines;
        int cardWidth = Math.max(0, (width - 2 * margin - (columns - 1) * gap) / columns);
        int cardHeight = Math.max(0, (height - 2 * margin - (rows - 1) * gap) / rows);
        return new CardGrid(count, columns, rows, cardWidth, cardHeight,
                (width - columns * cardWidth - (columns - 1) * gap) / 2,
                (height - rows * cardHeight - (rows - 1) * gap) / 2, gap, upright);
    }

    /** The first card is twice as large, along the shorter side of the screen. */
    boolean wideFirst() { return cards > 1 && cards % 2 == 1; }

    public int x(int card) { return left + place(card) % columns * (cardWidth + gap); }
    public int y(int card) { return top + place(card) / columns * (cardHeight + gap); }
    public int width(int card) { return card == 0 && wideFirst() && upright ? cardWidth * 2 + gap : cardWidth; }
    public int height(int card) { return card == 0 && wideFirst() && !upright ? cardHeight * 2 + gap : cardHeight; }

    /** In reading order. The places below and beside a large first card are taken. */
    int place(int card) {
        if (card == 0) return 0;
        boolean below = !wideFirst() && rows > 1;
        if (below && card == 1) return columns;
        int next = below ? card - 1 : card;
        for (int place = 1; ; place++) {
            boolean taken = wideFirst() ? place == (upright ? 1 : columns) : below && place == columns;
            if (!taken && --next == 0) return place;
        }
    }
}
