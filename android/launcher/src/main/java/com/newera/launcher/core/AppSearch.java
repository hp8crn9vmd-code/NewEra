package com.newera.launcher.core;

import java.text.Normalizer;
import java.util.Locale;

/** Case- and accent-insensitive matching of an app against a search query. */
public final class AppSearch {
    private AppSearch() {}

    public static String normalize(String text) {
        if (text == null) return "";
        String decomposed = Normalizer.normalize(text, Normalizer.Form.NFD);
        StringBuilder out = new StringBuilder(decomposed.length());
        for (int i = 0; i < decomposed.length(); i++) {
            char c = decomposed.charAt(i);
            if (Character.getType(c) != Character.NON_SPACING_MARK) out.append(c);
        }
        return out.toString().toLowerCase(Locale.ROOT).trim();
    }

    /** Prepare searchable text once per catalog entry, not once per keystroke. */
    public static String index(String label, String packageName) {
        return normalize(label) + " " + normalize(packageName);
    }

    public static final class Query {
        private final String[] tokens;

        private Query(String query) {
            String normalized = normalize(query);
            tokens = normalized.isEmpty() ? new String[0] : normalized.split("\\s+");
        }

        public boolean isEmpty() { return tokens.length == 0; }

        public boolean matchesIndexed(String indexed) {
            for (String token : tokens) {
                if (!indexed.contains(token)) return false;
            }
            return true;
        }
    }

    public static Query compile(String query) { return new Query(query); }

    /** Every whitespace-separated query token must appear in the label or the package name. */
    public static boolean matches(String label, String packageName, String query) {
        return compile(query).matchesIndexed(index(label, packageName));
    }
}
