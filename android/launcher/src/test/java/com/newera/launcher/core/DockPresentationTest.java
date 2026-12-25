package com.newera.launcher.core;

import static org.junit.Assert.*;
import org.junit.Test;

public class DockPresentationTest {
    @Test public void clockNeverDisplacesFavoritesOrControls(){
        assertFalse(DockPresentation.showClock(true,false,559,8,48,4,6,72));
        assertTrue(DockPresentation.showClock(true,false,560,8,48,4,6,72));
        assertTrue(DockPresentation.showClock(true,false,512,8,48,3,6,72));
    }

    @Test public void actualClockWidthHandlesLargeFonts(){
        assertFalse(DockPresentation.showClock(true,false,560,8,48,4,6,100));
        assertTrue(DockPresentation.showClock(true,false,588,8,48,4,6,100));
    }

    @Test public void preservesOneEmptyFavoriteCell(){
        assertFalse(DockPresentation.showClock(true,false,223,8,48,3,0,24));
        assertTrue(DockPresentation.showClock(true,false,224,8,48,3,0,24));
    }

    @Test public void optionalClockAndInvalidGeometryAreRejected(){
        assertFalse(DockPresentation.showClock(false,false,1000,8,48,4,6,72));
        assertFalse(DockPresentation.showClock(true,true,1000,8,48,4,6,72));
        assertFalse(DockPresentation.showClock(true,false,0,8,48,4,6,72));
        assertFalse(DockPresentation.showClock(true,false,Integer.MAX_VALUE,8,Integer.MAX_VALUE,4,6,72));
    }
}
