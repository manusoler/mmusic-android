package es.mmusic.android;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

final class AlbumDiscs {
    static final AlbumDiscs EMPTY = new AlbumDiscs(Collections.emptyList());

    record Disc(int number, int start, int end) {}

    private final List<Disc> discs;
    private final int[] headers;

    private AlbumDiscs(List<Disc> discs) {
        this.discs = discs;
        headers = new int[discs.size()];
        for (int i = 0; i < discs.size(); i++) headers[i] = discs.get(i).start + i;
    }

    // Album tracks arrive sorted by disc and track number.
    static AlbumDiscs from(List<Navidrome.Item> tracks) {
        if (tracks.isEmpty()) return EMPTY;
        ArrayList<Disc> groups = new ArrayList<>();
        int start = 0;
        int current = tracks.get(0).discNumber();
        for (int index = 1; index < tracks.size(); index++) {
            int disc = tracks.get(index).discNumber();
            if (disc != current) {
                groups.add(new Disc(current, start, index));
                start = index;
                current = disc;
            }
        }
        if (groups.isEmpty()) return EMPTY;
        groups.add(new Disc(current, start, tracks.size()));
        return new AlbumDiscs(groups);
    }

    int headerCount() { return headers.length; }

    Disc headerAt(int row) {
        int index = Arrays.binarySearch(headers, row);
        return index >= 0 ? discs.get(index) : null;
    }

    int trackIndex(int row) {
        if (headers.length == 0) return row;
        int position = Arrays.binarySearch(headers, row);
        if (position >= 0) return -1;
        int precedingHeaders = -position - 1;
        return row - precedingHeaders;
    }
}
