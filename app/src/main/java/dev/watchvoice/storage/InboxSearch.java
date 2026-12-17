package dev.watchvoice.storage;

import java.text.Normalizer;
import java.util.Locale;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/** Local transcript matching; it makes no change to the recording or any stored text. */
public final class InboxSearch {
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern SPACE = Pattern.compile("\\s+");

    private InboxSearch() {}

    public static Predicate<String> forQuery(String query) {
        String normalized = fold(query).trim();
        if (normalized.isEmpty()) return text -> true;
        String[] terms = SPACE.split(normalized);
        return transcript -> {
            String text = fold(transcript);
            for (String term : terms) if (!text.contains(term)) return false;
            return true;
        };
    }

    private static String fold(String value) {
        return MARKS.matcher(Normalizer.normalize(value, Normalizer.Form.NFD))
                .replaceAll("").toLowerCase(Locale.ROOT);
    }
}
