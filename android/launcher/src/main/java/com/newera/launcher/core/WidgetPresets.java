package com.newera.launcher.core;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * Named widget layouts. Names come from a fixed list, so nothing is typed on the car
 * screen. The active layout stays in the existing home layout preference; this object keeps
 * the active name and every preset's saved layout. Pure Java.
 *
 * <p>Stored form: {@code v1}, {@code active\tNAME}, then {@code NAME\t<WidgetLayout.encode()>}
 * per saved preset. Unknown names, malformed lines and invalid layouts are dropped.
 */
public final class WidgetPresets {
    public enum Preset { DAY, NIGHT, TRIP, COMMUTE }
    static final String VERSION = "v1";

    private Preset active = Preset.DAY;
    private final Map<Preset, WidgetLayout> saved = new EnumMap<>(Preset.class);

    public Preset active() { return active; }
    public boolean has(Preset preset) { return saved.containsKey(preset); }

    /** Records the active preset's layout after an editor save. */
    public void saveActive(WidgetLayout layout) { saved.put(active, Objects.requireNonNull(layout)); }

    /**
     * Switches to a preset. The current layout is kept as the active preset's layout; the
     * target's layout is returned. A preset that was never saved starts as a copy of the current
     * layout, so switching never shows an empty or invented layout.
     */
    public WidgetLayout switchTo(Preset target, WidgetLayout current) {
        Objects.requireNonNull(target);
        Objects.requireNonNull(current);
        saved.put(active, current);
        active = target;
        WidgetLayout next = saved.get(target);
        if (next == null) { next = current; saved.put(target, current); }
        return next;
    }

    public String encode() {
        StringBuilder out = new StringBuilder(VERSION).append("\nactive\t").append(active.name());
        for (var entry : saved.entrySet()) out.append('\n').append(entry.getKey().name()).append('\t').append(entry.getValue().encode());
        return out.toString();
    }

    public static WidgetPresets decode(String stored) {
        WidgetPresets presets = new WidgetPresets();
        if (stored == null || stored.length() > 8192) return presets;
        String[] lines = stored.split("\n", -1);
        if (!VERSION.equals(lines[0])) return presets;
        for (int i = 1; i < lines.length; i++) {
            String[] f = lines[i].split("\t", -1);
            if (f.length != 2) continue;
            try {
                if (f[0].equals("active")) { presets.active = Preset.valueOf(f[1]); continue; }
                Preset preset = Preset.valueOf(f[0]);
                // WidgetLayout.decode falls back to defaults on invalid input; keep only exact round trips.
                WidgetLayout layout = WidgetLayout.decode(f[1]);
                if (layout.encode().equals(f[1]) && !presets.saved.containsKey(preset)) presets.saved.put(preset, layout);
            } catch (IllegalArgumentException e) {
                // Unknown preset name: drop the line.
            }
        }
        return presets;
    }
}
