package es.mmusic.android;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class RecentSearches {
    static final int MAX_QUERY_LENGTH = 160;
    private static final int LIMIT = 8;
    private final SharedPreferences preferences;

    RecentSearches(SharedPreferences preferences) {
        this.preferences = preferences;
    }

    List<String> list(String account) {
        String encoded = preferences.getString(key(account), null);
        if (encoded == null) return Collections.emptyList();
        ArrayList<String> terms = new ArrayList<>(LIMIT);
        try {
            JSONArray entries = new JSONArray(encoded);
            for (int i = 0; i < Math.min(entries.length(), LIMIT); i++) {
                if (entries.opt(i) instanceof String term && !term.isEmpty() && term.length() <= MAX_QUERY_LENGTH) {
                    terms.add(term);
                }
            }
        } catch (JSONException ignored) {
            // A malformed history can be replaced by the next search.
        }
        return terms;
    }

    void remember(String account, String term) {
        if (term.isEmpty() || term.length() > MAX_QUERY_LENGTH) return;
        List<String> previous = list(account);
        if (!previous.isEmpty() && previous.get(0).equals(term)) return;
        ArrayList<String> updated = new ArrayList<>(LIMIT);
        updated.add(term);
        for (String older : previous) {
            if (updated.size() == LIMIT) break;
            if (!older.equalsIgnoreCase(term)) updated.add(older);
        }
        preferences.edit().putString(key(account), new JSONArray(updated).toString()).apply();
    }

    void clear(String account) {
        preferences.edit().remove(key(account)).apply();
    }

    private static String key(String account) {
        return "recent_searches_" + account;
    }
}
