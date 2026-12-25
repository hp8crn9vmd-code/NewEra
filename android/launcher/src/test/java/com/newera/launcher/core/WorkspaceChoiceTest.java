package com.newera.launcher.core;

import static org.junit.Assert.*;
import org.junit.Test;

public class WorkspaceChoiceTest {
    @Test public void unchangedSnapshotAcceptsChoice() {
        var choice = new WorkspaceChoice(1, 2, 3, 4, 1280, 900, 0);
        assertTrue(choice.matches(new WorkspaceChoice(1, 2, 3, 4, 1280, 900, 0)));
    }

    @Test public void staleSessionLayoutOperationAndDialogAreRejected() {
        var choice = new WorkspaceChoice(1, 2, 3, 4, 1280, 900, 0);
        assertFalse(choice.matches(new WorkspaceChoice(2, 2, 3, 4, 1280, 900, 0)));
        assertFalse(choice.matches(new WorkspaceChoice(1, 3, 3, 4, 1280, 900, 0)));
        assertFalse(choice.matches(new WorkspaceChoice(1, 2, 4, 4, 1280, 900, 0)));
        assertFalse(choice.matches(new WorkspaceChoice(1, 2, 3, 5, 1280, 900, 0)));
    }

    @Test public void changedViewportPageOrUnavailableStateIsRejected() {
        var choice = new WorkspaceChoice(1, 2, 3, 4, 1280, 900, 0);
        assertFalse(choice.matches(new WorkspaceChoice(1, 2, 3, 4, 900, 1280, 0)));
        assertFalse(choice.matches(new WorkspaceChoice(1, 2, 3, 4, 1280, 900, 1)));
        assertFalse(choice.matches(null));
    }
}
