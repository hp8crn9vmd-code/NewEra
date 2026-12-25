package com.headswap.desk.component.api;

import org.junit.Test;
import static org.junit.Assert.*;

public class EdgeWorkspaceSessionTest {
    private static final int FLAGS = ProfileContract.CAP_PROFILE_CHROME | ProfileContract.CAP_LAUNCH_APP
            | ProfileContract.CAP_SPLIT | ProfileContract.CAP_SPLIT_STATUS | ProfileContract.CAP_EDGE_WORKSPACE;

    @Test public void allCapabilitiesRequiredAndLegacyNeverCallsNewMethods() {
        int[] calls = {0};
        IDesktopPanelSession endpoint = new IDesktopPanelSession.Default() {
            @Override public boolean requestWorkspace(int edge,int dock,boolean visible,boolean split,int ratio,long rev) {
                calls[0]++; return true;
            }
        };
        for (int bit : new int[]{ProfileContract.CAP_PROFILE_CHROME, ProfileContract.CAP_LAUNCH_APP,
                ProfileContract.CAP_SPLIT, ProfileContract.CAP_SPLIT_STATUS, ProfileContract.CAP_EDGE_WORKSPACE}) {
            ProfileSession s = ProfileSession.fromWire(1, FLAGS & ~bit, endpoint);
            assertFalse(s.canUseEdgeWorkspace());
            assertFalse(s.requestWorkspace(0,48,true,false,500,1));
            assertNull(s.getWorkspaceStatus());
        }
        assertEquals(0,calls[0]);
        ProfileSession s = ProfileSession.fromWire(1, FLAGS, endpoint);
        for (int edge=0;edge<4;edge++) assertTrue(s.requestWorkspace(edge,48,true,true,500,edge+1));
        assertEquals(4,calls[0]);
    }

    @Test public void invalidRequestsFailBeforeRemoteCall() {
        IDesktopPanelSession endpoint = new IDesktopPanelSession.Default() {
            @Override public boolean requestWorkspace(int edge,int dock,boolean visible,boolean split,int ratio,long rev) {
                throw new AssertionError("Invalid request forwarded");
            }
        };
        ProfileSession s=ProfileSession.fromWire(1,FLAGS,endpoint);
        for (int edge : new int[]{-1,4,Integer.MAX_VALUE}) assertFalse(s.requestWorkspace(edge,48,true,false,500,1));
        for (int dock : new int[]{-1,0,4097}) assertFalse(s.requestWorkspace(0,dock,true,false,500,1));
        for (int ratio : new int[]{249,751}) assertFalse(s.requestWorkspace(0,48,true,true,ratio,1));
        for (long rev : new long[]{0,-1}) assertFalse(s.requestWorkspace(0,48,true,true,500,rev));
    }

    @Test public void expiredEndpointReturnsUnavailable() {
        IDesktopPanelSession endpoint = new IDesktopPanelSession.Default() {
            @Override public boolean requestWorkspace(int edge,int dock,boolean visible,boolean split,int ratio,long rev) {
                throw new SecurityException();
            }
            @Override public android.os.Bundle getWorkspaceStatus() { throw new SecurityException(); }
        };
        ProfileSession s=ProfileSession.fromWire(1,FLAGS,endpoint);
        assertFalse(s.requestWorkspace(0,48,true,true,500,1));
        assertNull(s.getWorkspaceStatus());
    }
}
