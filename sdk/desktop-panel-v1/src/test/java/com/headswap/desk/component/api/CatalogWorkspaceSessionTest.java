package com.headswap.desk.component.api;

import org.junit.Test;
import static org.junit.Assert.*;

public class CatalogWorkspaceSessionTest {
    private static final int FLAGS = ProfileContract.CAP_PROFILE_CHROME | ProfileContract.CAP_LAUNCH_APP
            | ProfileContract.CAP_SPLIT | ProfileContract.CAP_SPLIT_STATUS | ProfileContract.CAP_EDGE_WORKSPACE
            | ProfileContract.CAP_CATALOG_WORKSPACE;
    @Test public void capabilityIsAdditiveAndInvalidRequestsNeverReachHost() {
        int[] calls={0};
        IDesktopPanelSession endpoint=new IDesktopPanelSession.Default() {
            @Override public boolean requestCatalogWorkspace(int edge,int dock,int ratio,boolean first,long rev) {
                calls[0]++; return true;
            }
        };
        ProfileSession legacy=ProfileSession.fromWire(1,FLAGS & ~ProfileContract.CAP_CATALOG_WORKSPACE,endpoint);
        assertTrue(legacy.canUseEdgeWorkspace());
        assertFalse(legacy.requestCatalogWorkspace(2,48,430,false,1));
        ProfileSession s=ProfileSession.fromWire(1,FLAGS,endpoint);
        assertTrue(s.canUseCatalogWorkspace());
        assertFalse(s.requestCatalogWorkspace(4,48,430,false,1));
        assertFalse(s.requestCatalogWorkspace(2,0,430,false,1));
        assertFalse(s.requestCatalogWorkspace(2,48,751,false,1));
        assertFalse(s.requestCatalogWorkspace(2,48,430,false,0));
        assertEquals(0,calls[0]);
        assertTrue(s.requestCatalogWorkspace(2,48,430,false,1));
        assertTrue(s.requestCatalogWorkspace(1,48,700,true,2));
        assertEquals(2,calls[0]);
    }
    @Test public void missingEdgeAuthorityAndRevocationFailClosed() {
        IDesktopPanelSession endpoint=new IDesktopPanelSession.Default() {
            @Override public boolean requestCatalogWorkspace(int edge,int dock,int ratio,boolean first,long rev) {
                throw new SecurityException();
            }
        };
        assertFalse(ProfileSession.fromWire(1,FLAGS & ~ProfileContract.CAP_EDGE_WORKSPACE,endpoint).canUseCatalogWorkspace());
        assertFalse(ProfileSession.fromWire(1,FLAGS,endpoint).requestCatalogWorkspace(2,48,430,false,1));
    }
}
