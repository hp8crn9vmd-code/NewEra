package com.headswap.desk.dex;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public class ShellBridgePolicyTest {
    private static final String TOKEN = "0123456789abcdef0123456789abcdef";
    private static final String RESULT = "files/phone-activation-result-" + TOKEN + ".json";

    @Test public void onlyActivationFilesAreReadable() {
        assertTrue(ShellBridgePolicy.readable(PhoneActivationPolicy.REQUEST));
        assertTrue(ShellBridgePolicy.readable(ShellBridgePolicy.COMPUTER_STATUS));
        assertTrue(ShellBridgePolicy.readable(DisplayHelperRendezvous.RUN_AS_PATH));
        assertTrue(ShellBridgePolicy.readable(ShellBridgePolicy.RECOVERY_PROOF));
        assertTrue(ShellBridgePolicy.readable(ShellBridgePolicy.HUD_PREFERENCES));
        assertTrue(ShellBridgePolicy.readable(ShellBridgePolicy.UID));
        assertTrue(ShellBridgePolicy.readable(RESULT));
        for (String path : Arrays.asList(null, "", "files", "shared_prefs/startio_privacy_v1.xml",
                "files/../shared_prefs/aa.xml", "/files/phone-activation-request.json", "databases/x.db"))
            assertFalse(path, ShellBridgePolicy.readable(path));
    }

    @Test public void onlyPhoneResultsAreWritable() {
        assertTrue(ShellBridgePolicy.writable(RESULT));
        assertTrue(ShellBridgePolicy.writable(PhoneActivationPolicy.statusPath(TOKEN)));
        assertFalse(ShellBridgePolicy.writable(PhoneActivationPolicy.REQUEST));
        assertFalse(ShellBridgePolicy.writable(ShellBridgePolicy.COMPUTER_STATUS));
        assertFalse(ShellBridgePolicy.writable("files/phone-activation-result-" + TOKEN.toUpperCase() + ".json"));
        assertFalse(ShellBridgePolicy.writable(RESULT + ".tmp"));
    }

    @Test public void commandsUseTheUserOfTheUid() {
        String uri = "content://" + ShellBridgePolicy.AUTHORITY + "/" + PhoneActivationPolicy.REQUEST;
        assertEquals("content read --user 10 --uri " + uri, ShellBridgePolicy.readCommand(1_010_123, PhoneActivationPolicy.REQUEST));
        assertEquals(Arrays.asList("content", "write", "--user", "0", "--uri", "content://" + ShellBridgePolicy.AUTHORITY + "/" + RESULT),
            ShellBridgePolicy.writeArguments(10_123, RESULT));
        assertEquals("delete", ShellBridgePolicy.deleteArguments(10_123, RESULT).get(1));
    }

    @Test(expected = IllegalArgumentException.class) public void rejectsSystemUid() {
        ShellBridgePolicy.readCommand(2000, PhoneActivationPolicy.REQUEST);
    }

    @Test(expected = IllegalArgumentException.class) public void refusesToWriteTheRequest() {
        ShellBridgePolicy.writeArguments(10_123, PhoneActivationPolicy.REQUEST);
    }

    @Test public void mapsProviderUris() {
        assertEquals(RESULT, ShellBridgePolicy.path(ShellBridgePolicy.AUTHORITY, "/" + RESULT));
        assertNull(ShellBridgePolicy.path("other.authority", "/" + RESULT));
        assertNull(ShellBridgePolicy.path(ShellBridgePolicy.AUTHORITY, "/files/other.json"));
        assertNull(ShellBridgePolicy.path(ShellBridgePolicy.AUTHORITY, RESULT));
    }
}
