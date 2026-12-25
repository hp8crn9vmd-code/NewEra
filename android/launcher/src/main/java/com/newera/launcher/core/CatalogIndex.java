package com.newera.launcher.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/** Immutable catalog snapshot with stable display order and indexed component lookup. */
public final class CatalogIndex<T> {
    private final List<T> entries;
    private final Map<String, T> byKey;

    private CatalogIndex(LinkedHashMap<String, T> source) {
        entries = List.copyOf(source.values());
        byKey = Map.copyOf(source);
    }

    public static <T> CatalogIndex<T> of(List<T> entries, Function<T, String> keyOf) {
        LinkedHashMap<String, T> index = new LinkedHashMap<>();
        for (T entry : entries) {
            Objects.requireNonNull(entry, "Catalog entry");
            String key = Objects.requireNonNull(keyOf.apply(entry), "Catalog key");
            if (key.isEmpty()) throw new IllegalArgumentException("Empty catalog key");
            index.putIfAbsent(key, entry);
        }
        return new CatalogIndex<>(index);
    }

    public List<T> entries() { return entries; }
    public Set<String> keys() { return byKey.keySet(); }
    public T find(String key) { return key == null ? null : byKey.get(key); }

    /** Preserve the user's requested order and skip unavailable entries without mutating it. */
    public List<T> resolve(List<String> keys) {
        List<T> result = new ArrayList<>();
        for (String key : keys) {
            T entry = find(key);
            if (entry != null) result.add(entry);
        }
        return List.copyOf(result);
    }
}
