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

    static final int NEXT = 0;
    static final int UP = 1;
    static final int DOWN = 2;
    static final int LAST = 3;

    /**
     * Where {@code track} ends up in the playback order {@code order} after a move: right after {@code current},
     * one step earlier or later, or at the end. Returns -1 when the move makes no sense (the track is not in the
     * order, is already first or last, or is the current one for {@link #NEXT}).
     */
    static int target(int[] order, int track, int current, int where) {
        int from = indexOf(order, track);
        if (from == -1) return -1;
        int last = order.length - 1;
        return switch (where) {
            case NEXT -> {
                int anchor = indexOf(order, current);
                yield anchor == -1 || anchor == from ? -1 : (from < anchor ? anchor : anchor + 1);
            }
            case UP -> from > 0 ? from - 1 : -1;
            case DOWN -> from < last ? from + 1 : -1;
            case LAST -> from < last ? last : -1;
            default -> -1;
        };
    }

    /** Moves {@code track} so it sits at {@code position} of {@code order}, keeping the rest in their order. */
    static void move(int[] order, int track, int position) {
        int from = indexOf(order, track);
        if (from == -1 || position < 0 || position >= order.length || from == position) return;
        if (from < position) System.arraycopy(order, from + 1, order, from, position - from);
        else System.arraycopy(order, position, order, position + 1, from - position);
        order[position] = track;
    }

    private static int indexOf(int[] order, int track) {
        for (int position = 0; position < order.length; position++) if (order[position] == track) return position;
        return -1;
    }
}
