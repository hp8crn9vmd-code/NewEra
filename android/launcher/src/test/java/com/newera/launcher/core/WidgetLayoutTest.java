package com.newera.launcher.core;

import static com.newera.launcher.core.WidgetLayout.Kind.*;
import static org.junit.Assert.*;

import com.newera.launcher.core.WidgetLayout.Cell;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import org.junit.Test;

public class WidgetLayoutTest {
    private static List<Cell> cells(WidgetLayout layout, int dp) { return layout.renderPlan(dp).cells(); }

    @Test public void savedLayoutRoundTripsAndDraftIsIndependent() {
        var saved = WidgetLayout.defaults();
        var draft = saved.move(APPS, -4).change(VOICE, true, 3);
        assertEquals(NAVIGATION, saved.widgets().get(0).kind());
        assertEquals(APPS, draft.widgets().get(0).kind());
        assertEquals(draft.widgets(), WidgetLayout.decode(draft.encode()).widgets());
    }

    @Test public void theFirstPageShowsMapMusicPhoneWeatherAndApps() {
        assertEquals(List.of(new Cell(NAVIGATION, 0, 0, 1), new Cell(MUSIC, 0, 1, 2),
                new Cell(PHONE, 1, 0, 1), new Cell(WEATHER, 1, 1, 1), new Cell(APPS, 1, 2, 1)),
                cells(WidgetLayout.defaults(), 1200));
    }

    @Test public void aNarrowPageStacksTheCards() {
        var narrow = cells(WidgetLayout.defaults(), 400);
        assertEquals(5, narrow.size());
        for (int i = 0; i < narrow.size(); i++) assertEquals(new Cell(narrow.get(i).kind(), i, 0, 1), narrow.get(i));
    }

    @Test public void aCardWithNothingToShowLeavesItsPlaceToTheOthers() {
        assertEquals(List.of(new Cell(NAVIGATION, 0, 0, 1), new Cell(MUSIC, 0, 1, 2),
                new Cell(PHONE, 1, 0, 1), new Cell(APPS, 1, 1, 2)),
                WidgetLayout.defaults().renderPlan(1200, EnumSet.of(WEATHER)).cells());
        assertEquals("Music stands beside the page", List.of(new Cell(NAVIGATION, 0, 0, 1), new Cell(PHONE, 0, 1, 1),
                new Cell(WEATHER, 0, 2, 1), new Cell(APPS, 1, 0, 3)),
                WidgetLayout.defaults().renderPlan(1200, EnumSet.of(MUSIC)).cells());
        assertTrue(WidgetLayout.defaults().renderPlan(1200, EnumSet.allOf(WidgetLayout.Kind.class)).cells().isEmpty());
    }

    @Test public void equalPlansNeedNoNewViews() {
        var layout = WidgetLayout.defaults();
        assertEquals(layout.renderPlan(320), layout.renderPlan(459));
        assertEquals(layout.renderPlan(460), layout.renderPlan(1920));
        assertNotEquals(layout.renderPlan(459), layout.renderPlan(460));
        assertEquals("A hidden card may change", layout.renderPlan(800), layout.change(VOICE, false, 3).renderPlan(800));
        assertNotEquals(layout.renderPlan(800), layout.change(VOICE, true, 1).renderPlan(800));
        assertNotEquals(layout.renderPlan(800), layout.move(APPS, -4).renderPlan(800));
    }

    @Test public void theLastVisibleCardStays() {
        var layout = WidgetLayout.defaults();
        for (var kind : List.of(MUSIC, PHONE, WEATHER, APPS)) layout = layout.change(kind, false, 1);
        assertSame(layout, layout.change(NAVIGATION, false, 1));
        assertEquals(List.of(new Cell(NAVIGATION, 0, 0, 3)), cells(layout, 800));
    }

    @Test public void corruptUnknownDuplicateAndOlderLayoutsGiveTheDefault() {
        var defaults = WidgetLayout.defaults();
        String good = defaults.encode();
        for (String raw : new String[]{null, "", "v7", good + ";VOICE,0,1", good.replace("v7", "v6"), good.replace("PHONE", "MUSIC"),
                good.replace("PHONE", "CLOCK"), good.replace("MUSIC,1,2", "MUSIC,1,0"), good.replace("MUSIC,1,2", "MUSIC,1,4"),
                good.replace("MUSIC,1,2", "MUSIC,2,2"), good.replace("MUSIC,1,2", "MUSIC,1"), good.replace(",1,", ",0,"), "x".repeat(600),
                "v6;CLOCK,1,1;NAVIGATION,1,1;MUSIC,1,1;FAVORITES,1,4;WEATHER,0,1;VOICE,0,1;CONNECTION,0,1;PHONE,0,1"})
            assertEquals(raw, defaults.widgets(), WidgetLayout.decode(raw).widgets());
    }

    @Test public void everyVisibilityWidthAndScreenFillsItsRowsWithoutOverlap() {
        int kinds = WidgetLayout.Kind.values().length, count = 0, spans = (int) Math.pow(3, kinds);
        for (int visible = 1; visible < 1 << kinds; visible++) for (int wide = 0; wide < spans; wide += visible % 2 == 0 ? 7 : 5) {
            var model = WidgetLayout.defaults();
            // Enable all first: the rule that one card stays must not change the intended combination.
            for (var kind : WidgetLayout.Kind.values()) model = model.change(kind, true, 1);
            int rest = wide;
            for (var kind : WidgetLayout.Kind.values()) {
                model = model.change(kind, (visible & 1 << kind.ordinal()) != 0, rest % 3 + 1);
                rest /= 3;
            }
            assertEquals(model.widgets(), WidgetLayout.decode(model.encode()).widgets());
            for (int dp : new int[]{240, 800}) {
                var cells = cells(model, dp);
                assertEquals(Integer.bitCount(visible), cells.size());
                var occupied = new HashSet<Integer>();
                int rows = 0;
                for (var cell : cells) {
                    rows = Math.max(rows, cell.row() + 1);
                    for (int column = cell.column(); column < cell.column() + cell.span(); column++) {
                        assertTrue(column >= 0 && column < WidgetLayout.columns(dp));
                        assertTrue("Two cards in one place", occupied.add(cell.row() * 10 + column));
                    }
                }
                assertEquals("A hole in the page", rows * WidgetLayout.columns(dp), occupied.size());
                count++;
            }
        }
        assertTrue(count > 90_000);
    }

    @Test public void widthsGoFromAThirdToTheWholeRowAndBack() {
        assertEquals(1, WidgetLayout.columns(459));
        assertEquals(3, WidgetLayout.columns(460));
        assertEquals(2, WidgetLayout.nextSpan(1));
        assertEquals(WidgetLayout.FULL, WidgetLayout.nextSpan(2));
        assertEquals(1, WidgetLayout.nextSpan(WidgetLayout.FULL));
        assertThrows(IllegalArgumentException.class, () -> WidgetLayout.defaults().change(MUSIC, true, 0));
        assertThrows(IllegalArgumentException.class, () -> WidgetLayout.defaults().change(MUSIC, true, 4));
    }
}
