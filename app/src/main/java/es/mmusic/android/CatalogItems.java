package es.mmusic.android;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.RandomAccess;
import java.util.Set;

final class CatalogItems extends AbstractList<Navidrome.Item> implements RandomAccess {
    private final ArrayList<Navidrome.Item> items = new ArrayList<>();
    private final Set<String> ids = new HashSet<>();
    private int nextOffset;

    void append(List<Navidrome.Item> batch) {
        nextOffset += batch.size();
        for (Navidrome.Item item : batch) {
            if (ids.add(item.id)) items.add(item);
        }
        modCount++;
    }

    int nextOffset() { return nextOffset; }
    @Override public int size() { return items.size(); }
    @Override public Navidrome.Item get(int index) { return items.get(index); }
}
