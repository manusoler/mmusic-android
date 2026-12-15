package es.mmusic.android;

import java.util.List;

public final class MMusicLibraryIdsSmoke {
    public static void main(String[] args) {
        require(List.of("root").equals(LibraryIds.parse(LibraryIds.ROOT)), "root");
        require(List.of("album", "al/1 2").equals(LibraryIds.parse(LibraryIds.of(LibraryIds.ALBUM, "al/1 2"))),
                "album id with a slash and a space");
        require(List.of("song", "search", "a/b c", "s1").equals(
                LibraryIds.parse(LibraryIds.song(LibraryIds.SEARCH, "a/b c", "s1"))), "song from a search");
        require(List.of("song", "favorites", "", "s1").equals(
                LibraryIds.parse(LibraryIds.song(LibraryIds.FAVORITES, "", "s1"))), "favourite song");
        require(List.of("order", "RECENT").equals(LibraryIds.parse("order/RECENT")), "album order");

        for (String bad : new String[] {null, "", "album", "album/", "album/a/b", "song/album/a", "song/album//s",
                "song/album/a/", "other/x", "root/x", "album/%zz"}) {
            require(LibraryIds.parse(bad) == null, "rejected: " + bad);
        }

        List<Integer> all = List.of(0, 1, 2, 3, 4);
        require(List.of(0, 1).equals(LibraryIds.page(all, 0, 2)), "first page");
        require(List.of(4).equals(LibraryIds.page(all, 2, 2)), "last page");
        require(LibraryIds.page(all, 3, 2).isEmpty(), "past the end");
        require(all.equals(LibraryIds.page(all, 0, Integer.MAX_VALUE)), "unpaged");
        require(LibraryIds.page(all, Integer.MAX_VALUE, Integer.MAX_VALUE).isEmpty(), "no overflow");
        require(LibraryIds.page(all, -1, 2).isEmpty() && LibraryIds.page(all, 0, 0).isEmpty(), "invalid page");
        System.out.println("OK — library media ids round-trip, reject foreign ids and page without overflow.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
