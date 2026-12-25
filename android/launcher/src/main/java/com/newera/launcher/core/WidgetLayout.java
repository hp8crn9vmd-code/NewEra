package com.newera.launcher.core;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

/**
 * Which cards the Home page shows, in which order and how wide. Bounded and versioned; a draft
 * never mutates the saved layout. The time is not a card: the dock always shows it.
 */
public final class WidgetLayout {
    public enum Kind { NAVIGATION, MUSIC, PHONE, APPS, WEATHER, VOICE, CONNECTION }
    /** Widths are thirds of a row; this many is a whole row. */
    public static final int FULL = 3;
    public record Widget(Kind kind, boolean visible, int span) {
        public Widget {
            if (span < 1 || span > FULL) throw new IllegalArgumentException("Span");
        }
    }
    /** One card under the other on a narrow page, otherwise thirds of a row. */
    public static int columns(int availableDp) { return availableDp >= 460 ? FULL : 1; }
    /** A third, two thirds, the whole row, then back to a third. */
    public static int nextSpan(int span) { return span >= FULL ? 1 : span + 1; }
    public record Cell(Kind kind, int row, int column, int span) {}
    public record RenderPlan(int columns, List<Cell> cells) {
        public RenderPlan { cells = List.copyOf(cells); }
    }

    private static final String VERSION = "v7";
    private final List<Widget> widgets;

    private WidgetLayout(List<Widget> widgets) { this.widgets = List.copyOf(widgets); }

    /** The map and the music first, then calls, the weather if it is on, and the apps used last. */
    public static WidgetLayout defaults() {
        return new WidgetLayout(List.of(
                new Widget(Kind.NAVIGATION, true, 1), new Widget(Kind.MUSIC, true, 2),
                new Widget(Kind.PHONE, true, 1), new Widget(Kind.WEATHER, true, 1), new Widget(Kind.APPS, true, 1),
                new Widget(Kind.VOICE, false, 1), new Widget(Kind.CONNECTION, false, 1)));
    }

    public List<Widget> widgets() { return widgets; }

    public WidgetLayout change(Kind kind, boolean visible, int span) {
        List<Widget> result = new ArrayList<>(widgets);
        result.replaceAll(widget -> widget.kind() == kind ? new Widget(kind, visible, span) : widget);
        return result.stream().noneMatch(Widget::visible) ? this : new WidgetLayout(result);
    }

    public WidgetLayout move(Kind kind, int delta) {
        List<Widget> result = new ArrayList<>(widgets);
        for (int i = 0; i < result.size(); i++) if (result.get(i).kind() == kind) {
            int target = (int) Math.max(0, Math.min(result.size() - 1, (long) i + delta));
            result.add(target, result.remove(i));
            break;
        }
        return new WidgetLayout(result);
    }

    /** Move relative to a target identity, not a stale list index. */
    public WidgetLayout drop(Kind source, Kind target, boolean after) {
        if (source == null || target == null || source == target) return this;
        List<Widget> result = new ArrayList<>(widgets);
        Widget moving = null;
        for (Widget widget : result) if (widget.kind() == source) moving = widget;
        result.remove(moving);
        for (int i = 0; i < result.size(); i++) if (result.get(i).kind() == target) {
            result.add(i + (after ? 1 : 0), moving);
            break;
        }
        return result.equals(widgets) ? this : new WidgetLayout(result);
    }

    public RenderPlan renderPlan(int availableDp) { return renderPlan(availableDp, EnumSet.noneOf(Kind.class)); }

    /** @param absent cards with nothing to show now, such as the weather while it is switched off */
    public RenderPlan renderPlan(int availableDp, EnumSet<Kind> absent) {
        int columns = columns(availableDp);
        List<Cell> cells = new ArrayList<>();
        int row = 0, column = 0;
        for (Widget widget : widgets) {
            if (!widget.visible() || absent.contains(widget.kind())) continue;
            int span = Math.min(widget.span(), columns);
            if (column + span > columns) { row++; column = 0; }
            cells.add(new Cell(widget.kind(), row, column, span));
            column += span;
            if (column == columns) { row++; column = 0; }
        }
        // No hole at the end of a row: its last card takes the space that is left.
        for (int i = 0; i < cells.size(); i++) {
            Cell cell = cells.get(i);
            if (i + 1 == cells.size() || cells.get(i + 1).row() != cell.row())
                cells.set(i, new Cell(cell.kind(), cell.row(), cell.column(), columns - cell.column()));
        }
        return new RenderPlan(columns, cells);
    }

    public String encode() {
        StringBuilder text = new StringBuilder(VERSION);
        for (Widget widget : widgets)
            text.append(';').append(widget.kind().name()).append(',').append(widget.visible() ? 1 : 0).append(',').append(widget.span());
        return text.toString();
    }

    /** Anything that is not a complete layout of this version gives the default one. */
    public static WidgetLayout decode(String raw) {
        if (raw == null || raw.length() > 512) return defaults();
        String[] parts = raw.split(";", -1);
        if (!parts[0].equals(VERSION) || parts.length != Kind.values().length + 1) return defaults();
        List<Widget> items = new ArrayList<>();
        EnumSet<Kind> seen = EnumSet.noneOf(Kind.class);
        try {
            for (int i = 1; i < parts.length; i++) {
                String[] fields = parts[i].split(",", -1);
                if (fields.length != 3 || !fields[1].matches("[01]") || !fields[2].matches("[1-3]")) return defaults();
                Kind kind = Kind.valueOf(fields[0]);
                if (!seen.add(kind)) return defaults();
                items.add(new Widget(kind, fields[1].equals("1"), fields[2].charAt(0) - '0'));
            }
        } catch (IllegalArgumentException invalid) { return defaults(); }
        return items.stream().anyMatch(Widget::visible) ? new WidgetLayout(items) : defaults();
    }
}
