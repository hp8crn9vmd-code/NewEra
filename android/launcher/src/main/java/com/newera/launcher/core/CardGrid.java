package com.newera.launcher.core;

/**
 * Six cards of exactly the same size. The map is always at the top left with the phone below it, where a
 * driver on the left reaches them first; the four cards of the user follow in reading order.
 */
public record CardGrid(int columns, int rows, int cardWidth, int cardHeight, int left, int top, int gap) {
    public static final int CARDS = 6;

    /** Three columns on a wide screen, two on a high one. Pixels that cannot be shared go to the margin. */
    public static CardGrid measure(int width, int height, int margin, int gap) {
        int columns = width >= height ? 3 : 2, rows = CARDS / columns;
        int cardWidth = Math.max(0, (width - 2 * margin - (columns - 1) * gap) / columns);
        int cardHeight = Math.max(0, (height - 2 * margin - (rows - 1) * gap) / rows);
        return new CardGrid(columns, rows, cardWidth, cardHeight,
                (width - columns * cardWidth - (columns - 1) * gap) / 2,
                (height - rows * cardHeight - (rows - 1) * gap) / 2, gap);
    }

    public int x(int card) { return left + column(card) * (cardWidth + gap); }
    public int y(int card) { return top + row(card) * (cardHeight + gap); }

    int column(int card) { return card < 2 ? 0 : place(card) % columns; }
    int row(int card) { return card < 2 ? card : place(card) / columns; }

    /** The place in reading order, past the two that the map and the phone take. */
    private int place(int card) {
        int free = card - 2;
        for (int place = 0; ; place++) {
            if (place == 0 || place == columns) continue;
            if (free-- == 0) return place;
        }
    }
}
