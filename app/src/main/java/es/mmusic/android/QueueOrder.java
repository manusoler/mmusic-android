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

    static void moveAfter(int[] order, int track, int current) {
        int from = -1;
        int anchor = -1;
        for (int position = 0; position < order.length; position++) {
            if (order[position] == track) from = position;
            if (order[position] == current) anchor = position;
        }
        if (from == -1 || anchor == -1 || from == anchor) return;
        if (from < anchor) {
            System.arraycopy(order, from + 1, order, from, anchor - from);
            order[anchor] = track;
        } else {
            System.arraycopy(order, anchor + 1, order, anchor + 2, from - anchor - 1);
            order[anchor + 1] = track;
        }
    }
}
