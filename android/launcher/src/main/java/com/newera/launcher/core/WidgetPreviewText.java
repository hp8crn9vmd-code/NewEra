package com.newera.launcher.core;

import java.util.List;

/**
 * Editor preview text. Each tile shows the content its widget is showing now, taken
 * from the same source, never invented sample data. Text is bounded so a tile stays readable.
 */
public final class WidgetPreviewText {
    private WidgetPreviewText() {}
    public static final int MAX_CHARS = 48;

    /** Trims and bounds a live value; null or blank means the widget has nothing to show. */
    public static String clip(CharSequence value) {
        if (value == null) return null;
        String text = value.toString().replace('\n', ' ').trim();
        if (text.isEmpty()) return null;
        return text.length() <= MAX_CHARS ? text : text.substring(0, MAX_CHARS - 1).trim() + "…";
    }

    /** The first favorite labels and a count of the rest, for example "Maps, Music +3". */
    public static String favorites(List<String> labels, int shown) {
        if (labels == null || labels.isEmpty() || shown <= 0) return null;
        int count = Math.min(shown, labels.size());
        String head = String.join(", ", labels.subList(0, count));
        int rest = labels.size() - count;
        return clip(rest > 0 ? head + " +" + rest : head);
    }

    /** Joins the non-empty parts, such as a track title and artist. */
    public static String join(CharSequence first, CharSequence second) {
        String a = clip(first), b = clip(second);
        if (a == null) return b;
        if (b == null) return a;
        return clip(a + " · " + b);
    }
}
