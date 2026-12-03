package es.mmusic.android;

import java.util.Arrays;
import java.util.List;

final class ArtistIndex {
    static final ArtistIndex EMPTY = new ArtistIndex(java.util.Collections.emptyList());

    private final String[] names;
    private final int[] positions;

    ArtistIndex(List<Navidrome.ArtistGroup> groups) {
        names = new String[groups.size()];
        positions = new int[groups.size()];
        for (int i = 0; i < groups.size(); i++) {
            Navidrome.ArtistGroup group = groups.get(i);
            names[i] = group.name();
            positions[i] = group.position();
        }
    }

    String[] sections() { return names; }

    int firstPosition(int section) {
        if (positions.length == 0) return 0;
        return positions[Math.max(0, Math.min(section, positions.length - 1))];
    }

    int sectionAt(int position) {
        int index = Arrays.binarySearch(positions, position);
        return index >= 0 ? index : Math.max(0, -index - 2);
    }

    String headingAt(int position) {
        int index = Arrays.binarySearch(positions, position);
        return index >= 0 ? names[index] : "";
    }
}
