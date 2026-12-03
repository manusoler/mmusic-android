package es.mmusic.android;

import java.util.ArrayList;
import java.util.List;

final class FavoriteItems {
    private FavoriteItems() {}

    static List<Navidrome.Item> update(List<Navidrome.Item> items, Navidrome.Item changed, boolean starred) {
        boolean listed = false;
        for (Navidrome.Item item : items) {
            if (matches(item, changed)) {
                listed = true;
                break;
            }
        }
        if (listed == starred) return items;

        ArrayList<Navidrome.Item> updated = new ArrayList<>(items.size() + (starred ? 1 : -1));
        if (starred) {
            updated.add(changed);
            updated.addAll(items);
        } else {
            for (Navidrome.Item item : items) {
                if (!matches(item, changed)) updated.add(item);
            }
        }
        return updated;
    }

    static boolean matches(Navidrome.Item item, Navidrome.Item changed) {
        return item.kind == changed.kind && item.id.equals(changed.id);
    }
}
