package com.newera.launcher.core;

import static org.junit.Assert.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

public class ContrastTest {
    @Test public void knownRatios() {
        assertEquals(21.0, Contrast.ratio(0xff000000, 0xffffffff), 0.01);
        assertEquals(1.0, Contrast.ratio(0xff777777, 0xff777777), 0.0001);
        assertEquals(Contrast.ratio(0xff101720, 0xffeceff3), Contrast.ratio(0xffeceff3, 0xff101720), 0.0);
        assertEquals(4.48, Contrast.ratio(0xff777777, 0xffffffff), 0.01);
    }

    /** Every text color stays readable on every surface of the shipped palette. */
    @Test public void paletteTextMeetsAaOnEverySurface() throws Exception {
        Map<String, Integer> colors = palette();
        for (String text : new String[]{"text", "text_muted", "accent"})
            for (String surface : new String[]{"bg", "surface", "surface_high"}) {
                double ratio = Contrast.ratio(colors.get(text), colors.get(surface));
                assertTrue(text + " on " + surface + " = " + ratio, ratio >= Contrast.AA_TEXT);
            }
    }

    static Map<String, Integer> palette() throws Exception {
        Path file = Path.of("src/main/res/values/colors.xml");
        Matcher m = Pattern.compile("<color name=\"nl_(\\w+)\">#([0-9A-Fa-f]{8})</color>").matcher(Files.readString(file));
        Map<String, Integer> colors = new HashMap<>();
        while (m.find()) colors.put(m.group(1), (int) Long.parseLong(m.group(2), 16));
        for (String name : new String[]{"text", "text_muted", "accent", "bg", "surface", "surface_high"})
            assertTrue(name, colors.containsKey(name));
        return colors;
    }
}
