package com.newera.launcher.core;

import com.headswap.desk.component.api.WorkspaceBounds;
import org.junit.Test;
import static org.junit.Assert.*;

public class CatalogWorkspaceTest {
    @Test public void appCanGrowWithoutClosingCatalog() {
        var content=new WorkspaceBounds.Rect(56,0,1224,720);
        var a=CatalogWorkspace.measure(content,250,false,200,200);
        var b=CatalogWorkspace.measure(content,750,false,200,200);
        assertNotNull(a); assertNotNull(b);
        assertEquals(306,a.app().width());
        assertEquals(918,b.app().width());
        assertEquals(306,b.catalog().width());
        assertEquals(56,b.app().left());
    }
    @Test public void portraitStacksAndCatalogMayLead() {
        var p=CatalogWorkspace.measure(new WorkspaceBounds.Rect(0,48,720,1232),500,true,200,200);
        assertNotNull(p); assertFalse(p.horizontal());
        assertEquals(new WorkspaceBounds.Rect(0,48,720,616),p.catalog());
        assertEquals(new WorkspaceBounds.Rect(0,664,720,616),p.app());
    }
    @Test public void minimumSizesOverrideRequestedRatio() {
        var p=CatalogWorkspace.measure(new WorkspaceBounds.Rect(0,0,640,360),750,false,200,300);
        assertNotNull(p); assertEquals(340,p.app().width()); assertEquals(300,p.catalog().width());
        assertNull(CatalogWorkspace.measure(new WorkspaceBounds.Rect(0,0,400,300),500,false,250,200));
    }
    @Test public void allEdgesAndContinuousRatiosPartitionContent() {
        int cases=0;
        for (int[] wh:new int[][]{{1280,688},{688,1280},{800,800},{1920,1080}})
            for (var edge:WorkspaceBounds.Edge.values())
                for (int ratio=250;ratio<=750;ratio+=25)
                    for (boolean leading:new boolean[]{false,true}) {
                        var g=WorkspaceBounds.measure(wh[0],wh[1],edge,48,96,500);
                        assertNotNull(g);
                        var p=CatalogWorkspace.measure(g.content(),ratio,leading,160,160);
                        assertNotNull(p);
                        var a=p.app(); var b=p.catalog(); var c=g.content();
                        assertEquals((long)c.width()*c.height(),(long)a.width()*a.height()+(long)b.width()*b.height());
                        assertTrue(p.horizontal()?a.width()>=160&&b.width()>=160:a.height()>=160&&b.height()>=160);
                        if(p.horizontal()){
                            assertEquals(c.top(),a.top());assertEquals(c.top(),b.top());
                            assertEquals(c.left(),Math.min(a.left(),b.left()));
                            assertEquals(leading?b.left()+b.width():a.left()+a.width(),leading?a.left():b.left());
                        } else {
                            assertEquals(c.left(),a.left());assertEquals(c.left(),b.left());
                            assertEquals(c.top(),Math.min(a.top(),b.top()));
                            assertEquals(leading?b.top()+b.height():a.top()+a.height(),leading?a.top():b.top());
                        }
                        cases++;
                    }
        assertEquals(672,cases);
    }
}
