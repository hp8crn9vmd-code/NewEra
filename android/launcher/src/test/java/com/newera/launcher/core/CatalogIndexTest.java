package com.newera.launcher.core;

import static org.junit.Assert.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.Test;

public class CatalogIndexTest {
    private record Entry(String key, String label) {}

    @Test public void preservesOrderAndFirstDuplicate() {
        Entry a = new Entry("a/A", "A");
        Entry b = new Entry("b/B", "B");
        var catalog = CatalogIndex.of(List.of(b, a, new Entry("a/A", "Duplicate")), Entry::key);
        assertEquals(List.of(b, a), catalog.entries());
        assertSame(a, catalog.find("a/A"));
        assertEquals(Set.of("a/A", "b/B"), catalog.keys());
    }

    @Test public void resolvesFavoritesInUserOrderAndSkipsMissing() {
        Entry a = new Entry("a/A", "A");
        Entry b = new Entry("b/B", "B");
        var catalog = CatalogIndex.of(List.of(a, b), Entry::key);
        assertEquals(List.of(b, a), catalog.resolve(List.of("b/B", "missing/C", "a/A")));
        assertNull(catalog.find(null));
        assertNull(catalog.find("missing/C"));
    }

    @Test public void sourceMutationDoesNotChangeSnapshot() {
        Entry a = new Entry("a/A", "A");
        var source = new ArrayList<>(List.of(a));
        var catalog = CatalogIndex.of(source, Entry::key);
        source.clear();
        assertEquals(List.of(a), catalog.entries());
        assertEquals(Set.of("a/A"), catalog.keys());
        assertSame(a, catalog.find("a/A"));
        assertThrows(UnsupportedOperationException.class, () -> catalog.entries().clear());
        assertThrows(UnsupportedOperationException.class, () -> catalog.keys().clear());
    }

    @Test public void emptyCatalogAndInvalidKeys() {
        var catalog = CatalogIndex.of(List.<Entry>of(), Entry::key);
        assertTrue(catalog.entries().isEmpty());
        assertTrue(catalog.resolve(List.of("a/A")).isEmpty());
        assertThrows(IllegalArgumentException.class,
                () -> CatalogIndex.of(List.of(new Entry("", "Invalid")), Entry::key));
    }
}
