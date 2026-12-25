package com.newera.launcher.core;

import org.junit.Test;
import static org.junit.Assert.*;

public class AppKeyTest {
    @Test public void onlyAPackageWithAClassIsAnApp() {
        assertTrue(AppKey.valid("com.example/com.example.Main"));
        assertTrue(AppKey.valid("com.example/.Main"));
        for (String bad : new String[]{null, "", "com.example", "/Main", "com.example/", "a/b/c", "a b/c", "a/b\n", "a/\u00a0b", "a/b\u0000"})
            assertFalse(String.valueOf(bad), AppKey.valid(bad));
    }
}
