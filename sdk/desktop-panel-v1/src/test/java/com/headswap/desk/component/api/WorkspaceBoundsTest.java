package com.headswap.desk.component.api;

import org.junit.Test;
import static org.junit.Assert.*;
import static com.headswap.desk.component.api.WorkspaceBounds.*;

public class WorkspaceBoundsTest {
    @Test public void bottomMatchesLegacyHost() {
        Layout p = measure(1280,720,Edge.BOTTOM,48,96,600);
        assertNotNull(p);
        assertEquals(new Rect(0,0,768,672),p.first());
        assertEquals(new Rect(768,0,512,672),p.second());
        assertEquals(new Rect(0,672,1280,48),p.dock());
    }
    @Test public void topAndLeftOffsetAppCoordinates() {
        Layout top = measure(720,1280,Edge.TOP,80,96,500);
        assertNotNull(top);
        assertEquals(new Rect(0,80,720,600),top.first());
        assertEquals(new Rect(0,680,720,600),top.second());
        Layout left = measure(1280,720,Edge.LEFT,80,96,500);
        assertNotNull(left);
        assertEquals(new Rect(80,0,600,720),left.first());
        assertEquals(new Rect(680,0,600,720),left.second());
        assertEquals(new Rect(0,0,80,720),left.dock());
    }
    @Test public void invalidOrInsufficientBoundsAreRejected() {
        assertNull(measure(200,200,Edge.BOTTOM,0,96,500));
        assertNull(measure(1280,720,null,48,96,500));
        assertNull(measure(1280,720,Edge.TOP,-1,96,500));
        assertNull(measure(1280,720,Edge.LEFT,48,-1,500));
        assertNull(measure(1280,720,Edge.RIGHT,48,96,751));
        assertNull(measure(3841,720,Edge.RIGHT,48,96,500));
    }
    @Test public void allEdgesPartitionOwnedViewportWithoutOverlap() {
        int cases = 0;
        for (int[] wh : new int[][]{{640,360},{688,1280},{1280,720},{800,800},
                {1920,1080},{1080,1920},{3840,2160}})
            for (Edge edge : Edge.values())
                for (int dock : new int[]{0,24,48,96,500})
                    for (int ratio : new int[]{250,333,500,667,750}) {
                        Layout p = measure(wh[0],wh[1],edge,dock,96,ratio);
                        assertNotNull(p);
                        Rect a=p.first(), b=p.second(), d=p.dock(), c=p.content();
                        assertInside(a,wh); assertInside(b,wh); assertInside(d,wh);
                        assertTrue(a.width()>=128 && a.height()>=128);
                        assertTrue(b.width()>=128 && b.height()>=128);
                        assertFalse(overlap(a,b)); assertFalse(overlap(a,d)); assertFalse(overlap(b,d));
                        assertEquals(area(c),area(a)+area(b));
                        assertEquals((long)wh[0]*wh[1],area(a)+area(b)+area(d));
                        int thickness = edge==Edge.LEFT || edge==Edge.RIGHT ? d.width() : d.height();
                        int axis = edge==Edge.LEFT || edge==Edge.RIGHT ? wh[0] : wh[1];
                        assertTrue(thickness<=96 && thickness<=axis/5);
                        cases++;
                    }
        assertEquals(700,cases);
    }
    private static long area(Rect r) { return (long)r.width()*r.height(); }
    private static void assertInside(Rect r,int[] wh) {
        assertTrue(r.left()>=0 && r.top()>=0 && r.width()>=0 && r.height()>=0);
        assertTrue(r.left()+r.width()<=wh[0] && r.top()+r.height()<=wh[1]);
    }
    private static boolean overlap(Rect a,Rect b) {
        return area(a)>0 && area(b)>0 && a.left()<b.left()+b.width() && b.left()<a.left()+a.width()
                && a.top()<b.top()+b.height() && b.top()<a.top()+a.height();
    }
}
