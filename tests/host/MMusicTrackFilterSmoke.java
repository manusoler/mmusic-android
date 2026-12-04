package es.mmusic.android;

import java.util.List;

public final class MMusicTrackFilterSmoke {
    public static void main(String[] args) {
        Navidrome.Item first = song("uno", "La canción", "Björk", "Debut");
        Navidrome.Item second = song("dos", "Canción para ti", "Natalia Lafourcade", "Hasta la raíz");
        List<Navidrome.Item> tracks = List.of(first, second, first);
        require(TrackFilter.apply(tracks, " \u00a0 ") == tracks, "blank query reuses the visible tracks");
        require(TrackFilter.apply(tracks, "CANCION").equals(tracks), "accents and case are ignored");
        require(TrackFilter.apply(tracks, "debut  bjork").equals(List.of(first, first)),
                "terms across fields preserve order and duplicate playlist entries");
        require(TrackFilter.apply(tracks, "raiz\u00a0cancion").equals(List.of(second)), "unicode whitespace");
        require(TrackFilter.apply(tracks, "bjork raiz").isEmpty(), "all terms must match the same track");
        Thread.currentThread().interrupt();
        try {
            require(TrackFilter.apply(tracks, "cancion") == null, "superseded searches can stop early");
        } finally {
            Thread.interrupted();
        }
        System.out.println("OK — local track filtering across fields, accents, order, duplicates and cancellation.");
    }

    private static Navidrome.Item song(String id, String title, String artist, String album) {
        return new Navidrome.Item(new QueueStore.Track(id, title, artist, album, "", "", ""));
    }

    private static void require(boolean valid, String label) {
        if (!valid) throw new AssertionError(label);
    }
}
