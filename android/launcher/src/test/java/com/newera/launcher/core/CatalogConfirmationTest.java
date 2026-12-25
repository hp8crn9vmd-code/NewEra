package com.newera.launcher.core;

import org.junit.Test;
import static org.junit.Assert.*;

public class CatalogConfirmationTest {
    @Test public void leftDockAndTrailingCatalogUseLocalContentCoordinates(){
        assertEquals(new CatalogConfirmation.Applied(612,0,612,720),
            CatalogConfirmation.measure(2,56,1280,720,500,false,
              new int[]{0,0,56,720},new int[]{56,0,1224,720},new int[]{56,0,612,720},new int[]{668,0,612,720}));
    }
    @Test public void scaledProjectionDoesNotOverlapApp(){
        assertEquals(new CatalogConfirmation.Applied(612,0,612,720),
            CatalogConfirmation.measure(2,56,1280,720,500,false,
              new int[]{0,0,28,360},new int[]{28,0,612,360},new int[]{28,0,306,360},new int[]{334,0,306,360}));
    }
    @Test public void rejectsOverlapOrMalformedBounds(){
        assertNull(CatalogConfirmation.measure(2,56,1280,720,500,false,
              new int[]{0,0,56,720},new int[]{56,0,1224,720},new int[]{56,0,612,720},new int[]{667,0,613,720}));
        assertNull(CatalogConfirmation.measure(2,56,1280,720,500,false,null,null,null,null));
    }
}
