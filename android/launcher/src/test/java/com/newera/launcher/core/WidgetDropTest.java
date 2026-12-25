package com.newera.launcher.core;

import static com.newera.launcher.core.WidgetLayout.Kind.*;
import static org.junit.Assert.*;

import java.util.HashSet;
import org.junit.Test;

public class WidgetDropTest {
    @Test public void dropBeforeAndAfterUsesIdentity() {
        var original = WidgetLayout.defaults();
        var first = original.drop(APPS, NAVIGATION, false);
        assertEquals(APPS, first.widgets().get(0).kind());
        var last = first.drop(APPS, WEATHER, true);
        assertEquals(APPS, last.widgets().get(4).kind());
        assertEquals(NAVIGATION, original.widgets().get(0).kind());
    }

    @Test public void invalidOrSelfDropIsNoop() {
        var original = WidgetLayout.defaults();
        assertSame(original, original.drop(PHONE, PHONE, true));
        assertSame(original, original.drop(null, PHONE, true));
        assertSame(original, original.drop(PHONE, null, false));
    }

    @Test public void eachPairPreservesAllSettingsAndSerialization() {
        int cases = 0;
        for (var source : WidgetLayout.Kind.values()) for (var target : WidgetLayout.Kind.values()) for (boolean after : new boolean[]{false, true}) {
            var original = WidgetLayout.defaults().change(WEATHER, true, 3).change(NAVIGATION, false, 1).change(MUSIC, true, 1)
                    .change(VOICE, true, 2).change(CONNECTION, true, 1).change(PHONE, true, 3);
            var draft = original.drop(source, target, after);
            assertEquals(new HashSet<>(original.widgets()), new HashSet<>(draft.widgets()));
            assertEquals(WidgetLayout.Kind.values().length, draft.widgets().size());
            if (source != target) {
                int a = -1, b = -1;
                for (int i = 0; i < draft.widgets().size(); i++) {
                    if (draft.widgets().get(i).kind() == source) a = i;
                    if (draft.widgets().get(i).kind() == target) b = i;
                }
                assertEquals(after ? 1 : -1, a - b);
            }
            assertEquals(draft.widgets(), WidgetLayout.decode(draft.encode()).widgets());
            cases++;
        }
        assertEquals(98, cases);
    }
}
