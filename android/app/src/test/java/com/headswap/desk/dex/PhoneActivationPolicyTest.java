package com.headswap.desk.dex;

import org.junit.Test;
import static org.junit.Assert.*;

public final class PhoneActivationPolicyTest {
    private static final String TOKEN = "0123456789abcdef0123456789abcdef";
    private static String command(String path, int uid, String token) {
        return PhoneActivationPolicy.dispatchCommand(path, uid, token);
    }
    private static void rejected(Runnable call) {
        try { call.run(); fail("Expected rejection"); } catch (IllegalArgumentException expected) { }
    }
    @Test public void dispatchIsDetachedAndOnlyRunsTheOwnedEntry() {
        String text = command("/data/app/opaque/base.apk", 10123, TOKEN);
        assertTrue(text.contains("/system/bin/setsid /system/bin/nohup /system/bin/app_process / " + PhoneActivationPolicy.ENTRY));
        assertTrue(text.contains(" </dev/null >/dev/null 2>&1 &\n"));
        assertTrue(text.endsWith("echo HEADSWAP_PHONE_DISPATCHED=" + TOKEN));
        for (String forbidden : new String[]{"pm grant", "settings put", "force-stop", "pkill", "killall", "tcpip", "headswap_audio"})
            assertFalse(text.contains(forbidden));
    }
    @Test public void tokenAndUidCannotBecomeShellCode() {
        rejected(() -> command("/data/app/x/base.apk", 2000, TOKEN));
        rejected(() -> command("/data/app/x/base.apk", 0, TOKEN));
        rejected(() -> command("/data/app/x/base.apk", 10123, TOKEN + ";id"));
        rejected(() -> command("/sdcard/foreign.apk", 10123, TOKEN));
        rejected(() -> command("/data/app/a\n/base.apk", 10123, TOKEN));
    }
    @Test public void apkPathIsShellQuotedEvenWithMetacharacters() {
        String text = command("/data/app/a'$(id)/base.apk", 10123, TOKEN);
        assertTrue(text.startsWith("CLASSPATH='/data/app/a'\"'\"'$(id)/base.apk' "));
    }
    @Test public void expiredOrFutureBootTimeCannotRemainPending() {
        assertTrue(PhoneActivationPolicy.isPending(1000, 91000));
        assertFalse(PhoneActivationPolicy.isPending(1000, 91001));
        assertFalse(PhoneActivationPolicy.isPending(100000, 1000));
        assertFalse(PhoneActivationPolicy.isPending(-1, 0));
    }
    @Test public void aLateOldResultCannotOverwriteTheCurrentAttemptPath() {
        String old = PhoneActivationPolicy.statusPath(TOKEN);
        String current = PhoneActivationPolicy.statusPath("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
        java.util.Map<String, String> files = new java.util.HashMap<>();
        files.put(current, "READY");
        files.put(old, "FAILED");
        assertEquals("READY", files.get(current));
        assertNotEquals(old, current);
        rejected(() -> PhoneActivationPolicy.statusPath("../request"));
        rejected(() -> PhoneActivationPolicy.statusPath(TOKEN + ";rm"));
    }
    @Test public void unsupportedPanelRequiresAnExplicitMarkerAndSuccessfulBaseActivation() {
        String success = "HEADSWAP_PANEL_UNAVAILABLE\nHEADSWAP_READY\n";
        assertEquals("READY_WITHOUT_PANEL", PhoneActivationPolicy.resultPhase(0, success, true));
        assertEquals("READY", PhoneActivationPolicy.resultPhase(0, success, false));
        assertEquals("READY", PhoneActivationPolicy.resultPhase(0, "HEADSWAP_READY\n", true));
        assertEquals("FAILED", PhoneActivationPolicy.resultPhase(1, success, true));
        assertEquals("FAILED", PhoneActivationPolicy.resultPhase(0, "HEADSWAP_PANEL_UNAVAILABLE\n", true));
        assertEquals("FAILED", PhoneActivationPolicy.resultPhase(0, "Error: HEADSWAP_READY\n", true));
    }

    @Test public void requestsBeforeTheLoggingUpdateCannotRestoreAnOldFailureScreen() {
        assertFalse(PhoneActivationPolicy.sameBuild(0, 23));
        assertFalse(PhoneActivationPolicy.sameBuild(22, 23));
        assertTrue(PhoneActivationPolicy.sameBuild(23, 23));
    }

    @Test public void onlyAReceiptFromThisBootCanBeResumed() {
        assertTrue(PhoneActivationPolicy.sameBoot(23, 23));
        assertFalse(PhoneActivationPolicy.sameBoot(22, 23));
        assertFalse(PhoneActivationPolicy.sameBoot(Integer.MIN_VALUE, 23));
        assertTrue(PhoneActivationPolicy.sameBoot(-1, -1)); // Devices that do not expose the boot count.
    }

    @Test public void diagnosticRetainsFailureReasonButOmitsPairingAndActivationSecrets() {
        String output = PhoneActivationPolicy.logMessage("panel error\n" + TOKEN + " 123456");
        assertTrue(output.contains("panel error"));
        assertFalse(output.contains(TOKEN));
        assertFalse(output.contains("123456"));
        assertEquals("", PhoneActivationPolicy.logMessage("-----BEGIN PRIVATE KEY-----"));
    }

    /** Gently, for NewEra alone, and never by force: then Android skips what it has done already. */
    @Test public void theCodeIsCompiledInTheBackground() {
        String command = PhoneActivationPolicy.settleCommand();
        assertTrue(command.contains("$(cmd package compile -r bg-dexopt " + ManualAccessPolicy.PACKAGE + " 2>&1)"));
        assertFalse(command.contains(" -f"));
        assertFalse(command.contains(" -a "  + ManualAccessPolicy.PACKAGE));
    }

    @Test public void onlyBoundedFailureLineIsPersisted() {
        String text = "unrelated log\nActivation not completed: Turn on USB audio\nHEADSWAP_READY\n";
        assertEquals("Turn on USB audio", PhoneActivationPolicy.failureMessage(text));
        assertTrue(PhoneActivationPolicy.failureMessage("Activation not completed: " + new String(new char[1000]).replace('\0', 'x')).length() <= 640);
        assertFalse(PhoneActivationPolicy.failureMessage("Activation not completed: -----BEGIN PRIVATE KEY-----").contains("PRIVATE KEY"));
    }
}
