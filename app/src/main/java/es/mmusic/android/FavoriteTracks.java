package es.mmusic.android;

import java.util.ArrayList;
import java.util.List;

final class FavoriteTracks {
    private FavoriteTracks() {}

    static List<Navidrome.Item> update(List<Navidrome.Item> items, Navidrome.Item song, boolean starred) {
        boolean listed = false;
        for (Navidrome.Item item : items) {
            if (isSong(item, song.id)) {
                listed = true;
                break;
            }
        }
        if (listed == starred) return items;

        ArrayList<Navidrome.Item> updated = new ArrayList<>(items.size() + (starred ? 1 : -1));
        if (starred) {
            updated.add(song);
            updated.addAll(items);
        } else {
            for (Navidrome.Item item : items) {
                if (!isSong(item, song.id)) updated.add(item);
            }
        }
        return updated;
    }

    private static boolean isSong(Navidrome.Item item, String id) {
        return item.kind == Navidrome.Kind.SONG && item.id.equals(id);
    }
}
