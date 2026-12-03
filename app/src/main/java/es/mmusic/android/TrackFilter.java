package es.mmusic.android;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

final class TrackFilter {
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern TERMS = Pattern.compile("[\\s\\p{Z}]+");

    private TrackFilter() {}

    static List<Navidrome.Item> apply(List<Navidrome.Item> tracks, String query) {
        String normalized = fold(query).trim();
        if (normalized.isEmpty()) return tracks;
        String[] terms = TERMS.split(normalized);
        if (terms.length == 0) return tracks;
        ArrayList<Navidrome.Item> matches = new ArrayList<>();
        for (Navidrome.Item track : tracks) {
            if (Thread.currentThread().isInterrupted()) return null;
            String text = fold(track.name + " " + track.artist + " " + track.album);
            if (matchesAll(text, terms)) matches.add(track);
        }
        return matches;
    }

    private static boolean matchesAll(String text, String[] terms) {
        for (String term : terms) {
            if (!text.contains(term)) return false;
        }
        return true;
    }

    private static String fold(String value) {
        return MARKS.matcher(Normalizer.normalize(value, Normalizer.Form.NFD))
                .replaceAll("").toLowerCase(Locale.ROOT);
    }
}
