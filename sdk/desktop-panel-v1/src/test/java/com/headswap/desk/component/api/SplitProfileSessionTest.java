package com.headswap.desk.component.api;

import org.junit.Test;
import static org.junit.Assert.*;

public class SplitProfileSessionTest {
    @Test public void splitRequiresAllNegotiatedCapabilitiesAndRejectsInvalidArguments() {
        int[] calls = {0};
        IDesktopPanelSession endpoint = new IDesktopPanelSession.Default() {
            @Override public boolean setSplitLayout(boolean enabled, int ratio, int dock) { calls[0]++; return true; }
            @Override public boolean requestLaunchInPane(int pane, String pkg, String activity) { calls[0]++; return true; }
        };
        int flags = ProfileContract.CAP_SPLIT | ProfileContract.CAP_PROFILE_CHROME | ProfileContract.CAP_LAUNCH_APP;
        for (int bit : new int[] {ProfileContract.CAP_SPLIT, ProfileContract.CAP_PROFILE_CHROME, ProfileContract.CAP_LAUNCH_APP}) {
            ProfileSession session = ProfileSession.fromWire(1, flags & ~bit, endpoint);
            assertFalse(session.canUseSplit());
            assertFalse(session.setSplitLayout(true, 500, 40));
            assertFalse(session.requestLaunchInPane(0, "org.example.app", "org.example.Main"));
        }
        ProfileSession session = ProfileSession.fromWire(1, flags, endpoint);
        assertTrue(session.canUseSplit());
        for (int ratio : new int[] {-1, 249, 751, Integer.MAX_VALUE}) assertFalse(session.setSplitLayout(true, ratio, 40));
        assertFalse(session.setSplitLayout(true, 500, -1));
        assertFalse(session.setSplitLayout(true, 500, 4097));
        assertFalse(session.requestLaunchInPane(2, "org.example.app", "org.example.Main"));
        assertFalse(session.requestLaunchInPane(0, null, "org.example.Main"));
        assertFalse(session.requestLaunchInPane(0, "org.example.app", " "));
        assertEquals(0, calls[0]);
        assertTrue(session.setSplitLayout(true, 250, 40));
        assertTrue(session.setSplitLayout(false, 750, 0));
        assertTrue(session.requestLaunchInPane(1, "org.example.app", "org.example.Main"));
        assertEquals(3, calls[0]);
    }

    @Test public void unavailableEndpointFailsClosed() {
        IDesktopPanelSession endpoint = new IDesktopPanelSession.Default() {
            @Override public boolean setSplitLayout(boolean enabled, int ratio, int dock) { throw new SecurityException(); }
            @Override public boolean requestLaunchInPane(int pane, String pkg, String activity) { throw new SecurityException(); }
        };
        ProfileSession s = ProfileSession.fromWire(1, ProfileContract.CAP_SPLIT | ProfileContract.CAP_PROFILE_CHROME | ProfileContract.CAP_LAUNCH_APP, endpoint);
        assertFalse(s.setSplitLayout(true, 500, 40));
        assertFalse(s.requestLaunchInPane(0, "org.example.app", "org.example.Main"));
    }
}
