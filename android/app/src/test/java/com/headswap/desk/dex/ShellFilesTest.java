package com.headswap.desk.dex;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.FileNotFoundException;
import org.junit.Test;

public class ShellFilesTest {
    /** Only what NewEra itself says ends the question. Anything else leads to Android's own command. */
    @Test public void aRefusalIsAnAnswerAndAStrangeAndroidIsNot() {
        assertTrue(ShellFiles.isAnswer(new FileNotFoundException("no such file")));
        assertTrue(ShellFiles.isAnswer(new SecurityException("not readable")));
        assertFalse(ShellFiles.isAnswer(new NoSuchMethodException("openFile")));
        assertFalse(ShellFiles.isAnswer(new IllegalStateException("Provider unavailable")));
        assertFalse(ShellFiles.isAnswer(null));
    }

    @Test public void onlyResultsOfAnActivationAreWritten() {
        assertThrows(IllegalArgumentException.class, () -> ShellFiles.write(10_123, ShellBridgePolicy.HUD_PREFERENCES, new byte[1]));
        assertThrows(IllegalArgumentException.class, () -> ShellFiles.delete(10_123, PhoneActivationPolicy.REQUEST));
    }
}
