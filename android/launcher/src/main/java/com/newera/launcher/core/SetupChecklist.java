package com.newera.launcher.core;

import java.util.List;

/**
 * first-run setup on the phone: a short checklist over existing settings only.
 * It adds no setting. Each item is derived from stored values, so it can never claim
 * a step the user has not done. It is shown until the user hides it once.
 */
public final class SetupChecklist {
    public enum Step { NAVIGATION, FAVORITES, VOICE, PHONE, WEATHER }
    public enum Status { DONE, OPEN }
    public record Item(Step step, Status status, boolean optional) {}

    private SetupChecklist() {}

    public static List<Item> items(boolean navigationSet, int favorites, boolean voiceSet,
                                   boolean phoneSet, boolean weatherOn) {
        return List.of(
                new Item(Step.NAVIGATION, navigationSet ? Status.DONE : Status.OPEN, false),
                new Item(Step.FAVORITES, favorites > 0 ? Status.DONE : Status.OPEN, false),
                new Item(Step.VOICE, voiceSet ? Status.DONE : Status.OPEN, true),
                new Item(Step.PHONE, phoneSet ? Status.DONE : Status.OPEN, true),
                new Item(Step.WEATHER, weatherOn ? Status.DONE : Status.OPEN, true));
    }

    /** Required steps not done yet. */
    public static int remaining(List<Item> items) {
        int open = 0;
        for (Item item : items) if (!item.optional() && item.status() == Status.OPEN) open++;
        return open;
    }

    public static boolean show(boolean phoneScreen, boolean hidden) {
        return phoneScreen && !hidden;
    }
}
