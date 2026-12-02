package es.mmusic.android;

final class QueueOrder {
    private QueueOrder() {}

    static int[] insert(int[] currentOrder, int playlistIndex, int after) {
        int[] updated = new int[currentOrder.length + 1];
        int position = 0;
        for (int item : currentOrder) {
            updated[position++] = item >= playlistIndex ? item + 1 : item;
            if (item == after) updated[position++] = playlistIndex;
        }
        if (position < updated.length) updated[position] = playlistIndex;
        return updated;
    }
}
