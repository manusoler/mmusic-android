package es.mmusic.android;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class MMusicQueueOrderSmoke {
    public static void main(String[] args) {
        check(new int[]{3, 0, 2, 1}, 3, 2, new int[]{4, 0, 2, 3, 1});
        check(new int[]{3, 0, 2, 1}, 4, -1, new int[]{3, 0, 2, 1, 4});
        check(new int[0], 0, -1, new int[]{0});
        for (int size = 1; size <= 6; size++) setup(new int[size], 0);
        System.out.println("OK — inserts at the next or last play position while preserving shuffled order.");
    }

    private static void setup(int[] order, int length) {
        if (length == order.length) {
            for (int current : order) validate(order, current + 1, current);
            validate(order, order.length, -1);
            return;
        }
        for (int candidate = 0; candidate < order.length; candidate++) {
            boolean used = false;
            for (int position = 0; position < length; position++) used |= order[position] == candidate;
            if (used) continue;
            order[length] = candidate;
            setup(order, length + 1);
        }
    }

    private static void validate(int[] before, int insertion, int after) {
        int[] actual = QueueOrder.insert(before, insertion, after);
        int expectedPosition = before.length;
        List<Integer> unaffected = new ArrayList<>();
        for (int i = 0; i < before.length; i++) {
            if (before[i] == after) expectedPosition = i + 1;
            unaffected.add(before[i]);
        }
        if (actual.length != before.length + 1 || actual[expectedPosition] != insertion) {
            throw new AssertionError("Wrong new position: " + Arrays.toString(actual));
        }
        List<Integer> original = new ArrayList<>();
        for (int value : actual) if (value != insertion) original.add(value > insertion ? value - 1 : value);
        if (!unaffected.equals(original)) throw new AssertionError("Existing order altered");
    }

    private static void check(int[] order, int index, int after, int[] expected) {
        if (!Arrays.equals(expected, QueueOrder.insert(order, index, after))) throw new AssertionError();
    }
}
