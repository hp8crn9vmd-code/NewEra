package com.newera.launcher.core;

import org.junit.Test;

import static org.junit.Assert.*;

public class SymbolBoxTest {
    private static final int SIDE = 40;

    private static int[] block(int left, int top, int right, int bottom, int color) {
        int[] pixels = new int[SIDE * SIDE];
        for (int y = top; y < bottom; y++) for (int x = left; x < right; x++) pixels[y * SIDE + x] = color;
        return pixels;
    }

    @Test public void theBoxFitsTheDrawing() {
        SymbolBox box = SymbolBox.find(block(10, 5, 22, 33, 0xff000000), SIDE);
        assertEquals(new SymbolBox(10, 5, 22, 33), box);
        assertEquals(12, box.width());
        assertEquals(28, box.height());
    }

    @Test public void aLayerWithoutADrawingIsRefused() {
        assertNull("Empty", SymbolBox.find(new int[SIDE * SIDE], SIDE));
        assertNull("Nearly transparent", SymbolBox.find(block(5, 5, 30, 30, 0x20ffffff), SIDE));
        assertNull("A few pixels", SymbolBox.find(block(5, 5, 8, 8, 0xffffffff), SIDE));
        assertNull("A filled area", SymbolBox.find(block(0, 0, SIDE, SIDE, 0xffffffff), SIDE));
        int[] disc = new int[SIDE * SIDE];
        for (int y = 0; y < SIDE; y++) for (int x = 0; x < SIDE; x++)
            if (Math.hypot(x - SIDE / 2.0, y - SIDE / 2.0) < SIDE / 2.0) disc[y * SIDE + x] = 0xffffffff;
        assertNull("A filled circle", SymbolBox.find(disc, SIDE));
    }

    @Test public void aLargeOutlineIsADrawing() {
        int[] frame = block(1, 1, 39, 39, 0xff000000);
        for (int y = 6; y < 34; y++) for (int x = 6; x < 34; x++) frame[y * SIDE + x] = 0;
        assertEquals(new SymbolBox(1, 1, 39, 39), SymbolBox.find(frame, SIDE));
    }
}
