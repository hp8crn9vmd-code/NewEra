package com.newera.launcher.core;
import org.junit.Test;
import static org.junit.Assert.*;
public class CatalogDragTest {
    @Test public void trailingHandleGrowsAppInPositiveDirection(){
        assertEquals(650,CatalogDrag.ratio(1000,400,50,true));
        assertEquals(500,CatalogDrag.ratio(1000,400,-100,true));
    }
    @Test public void leadingHandleReversesDirectionAndClamps(){
        assertEquals(700,CatalogDrag.ratio(1000,400,-100,false));
        assertEquals(750,CatalogDrag.ratio(1000,400,10000,true));
        assertEquals(250,CatalogDrag.ratio(1000,400,-10000,true));
    }
    @Test public void invalidGestureIsNotSubmitted(){
        assertEquals(-1,CatalogDrag.ratio(0,0,10,true));
        assertEquals(-1,CatalogDrag.ratio(1000,1000,10,true));
        assertEquals(-1,CatalogDrag.ratio(1000,400,Float.NaN,true));
    }

    private CatalogDrag.Geometry geometry(int session, long ticket, boolean horizontal, int width) {
        return new CatalogDrag.Geometry(session,ticket,horizontal,width,1000,600,0,400,400);
    }
    @Test public void validGestureSubmitsOnlyAfterMinimumMovement() {
        var g=geometry(1,2,true,1000);
        var drag=CatalogDrag.Gesture.begin(g,0,100);
        assertNotNull(drag);
        assertEquals(650,drag.preview(g,0,150));
        assertEquals(-1,drag.finish(g,0,103,4));
        assertEquals(650,drag.finish(g,0,150,4));
    }
    @Test public void staleSessionTicketOrientationAndSizeAreRejected() {
        var g=geometry(1,2,true,1000);
        var drag=CatalogDrag.Gesture.begin(g,0,100);
        for(var changed:new CatalogDrag.Geometry[]{geometry(2,2,true,1000),
            geometry(1,3,true,1000),geometry(1,2,false,1000),geometry(1,2,true,1200),null}) {
            assertEquals(-1,drag.finish(changed,0,150,4));
        }
        assertEquals(-1,drag.finish(new CatalogDrag.Geometry(1,2,true,1000,1000,500,0,400,400),0,150,4));
    }
    @Test public void invalidPointerAndNonFiniteCoordinatesAreRejected() {
        var g=geometry(1,2,true,1000);
        var drag=CatalogDrag.Gesture.begin(g,0,100);
        assertEquals(-1,drag.finish(g,1,150,4));
        assertEquals(-1,drag.finish(g,0,Float.NaN,4));
        assertNull(CatalogDrag.Gesture.begin(null,0,100));
        assertNull(CatalogDrag.Gesture.begin(g,0,Float.POSITIVE_INFINITY));
    }
}
