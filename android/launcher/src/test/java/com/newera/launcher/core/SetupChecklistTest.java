package com.newera.launcher.core;

import static org.junit.Assert.*;

import com.newera.launcher.core.SetupChecklist.Status;
import com.newera.launcher.core.SetupChecklist.Step;
import java.util.List;
import org.junit.Test;

public class SetupChecklistTest {
    @Test public void freshInstallHasTwoRequiredStepsOpen() {
        var items = SetupChecklist.items(false, 0, false, false, false);
        assertEquals(List.of(Step.NAVIGATION, Step.FAVORITES, Step.VOICE, Step.PHONE, Step.WEATHER),
                items.stream().map(SetupChecklist.Item::step).toList());
        assertEquals(2, SetupChecklist.remaining(items));
    }

    @Test public void statusFollowsStoredValuesOnly() {
        var items = SetupChecklist.items(true, 1, true, false, true);
        assertEquals(Status.DONE, items.get(0).status());
        assertEquals(Status.DONE, items.get(1).status());
        assertEquals(Status.DONE, items.get(2).status());
        assertEquals(Status.OPEN, items.get(3).status());
        assertEquals(Status.DONE, items.get(4).status());
        assertEquals(0, SetupChecklist.remaining(items));
        assertEquals(1, SetupChecklist.remaining(SetupChecklist.items(true, 0, true, true, true)));
    }

    @Test public void shownOnThePhoneUntilHidden() {
        assertTrue(SetupChecklist.show(true, false));
        assertFalse(SetupChecklist.show(true, true));
        assertFalse(SetupChecklist.show(false, false));
    }
}
