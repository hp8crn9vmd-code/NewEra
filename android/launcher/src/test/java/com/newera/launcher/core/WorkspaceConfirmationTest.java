package com.newera.launcher.core;

import org.junit.Test;
import static org.junit.Assert.*;
import static com.newera.launcher.core.WorkspaceConfirmation.confirmedThickness;

public class WorkspaceConfirmationTest {
    @Test public void verticalDockUsesWidthScaleAndExactObservedBounds() {
        assertEquals(56,confirmedThickness(2,56,1280,720,false,500,
                new int[]{0,0,28,540},new int[]{28,0,612,540},new int[]{28,0,612,540},null));
        assertEquals(0,confirmedThickness(2,56,1280,720,false,500,
                new int[]{0,0,42,540},new int[]{42,0,598,540},new int[]{42,0,598,540},null));
    }
    @Test public void topSplitMustObserveBothExactWindows() {
        int[] dock={0,0,720,48},content={0,48,720,1232},first={0,48,720,616},second={0,664,720,616};
        assertEquals(48,confirmedThickness(1,48,720,1280,true,500,dock,content,first,second));
        assertEquals(0,confirmedThickness(1,48,720,1280,true,500,dock,content,first,null));
        assertEquals(0,confirmedThickness(1,48,720,1280,true,500,dock,content,first,new int[]{0,663,720,617}));
    }
    @Test public void rejectsMalformedOrUnrequestedGeometry() {
        assertEquals(0,confirmedThickness(0,48,1280,720,false,500,null,null,null,null));
        assertEquals(0,confirmedThickness(4,48,1280,720,false,500,null,null,null,null));
        assertEquals(0,confirmedThickness(0,48,1280,720,false,500,
                new int[]{0,672,1280,48},new int[]{0,0,1280,672},new int[]{0,0,1280,671},null));
    }
}
