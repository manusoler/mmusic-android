package es.mmusic.android;

import org.xml.sax.Attributes;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

record SongLyrics(List<Line> lines, boolean synced) {
    static final SongLyrics EMPTY = new SongLyrics(Collections.emptyList(), false);
    record Line(String text, long startMs) {}

    int currentLine(long positionMs) {
        int low = 0;
        int high = lines.size();
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (lines.get(middle).startMs <= positionMs) low = middle + 1;
            else high = middle;
        }
        return low - 1;
    }

    static final class Xml {
        private static final int MAX_LINES = 512;
        private static final int MAX_CHARS = 32_000;
        private SongLyrics best = EMPTY;
        private ArrayList<Line> lines;
        private StringBuilder text;
        private boolean timed, hasText;
        private int offset, remaining;
        private long start;

        void start(String name, int depth, String parent, Attributes attributes) {
            if (depth == 2 && "lyricsList".equals(parent) && name.equals("structuredLyrics") && !best.synced) {
                lines = new ArrayList<>();
                timed = Boolean.parseBoolean(attributes.getValue("synced"));
                offset = number(attributes.getValue("offset"), 0);
                remaining = MAX_CHARS;
                hasText = false;
            } else if (lines != null && depth == 3 && name.equals("line") && lines.size() < MAX_LINES
                    && remaining > 0) {
                int timestamp = number(attributes.getValue("start"), -1);
                if (timestamp < 0) timed = false;
                // A positive offset moves the line earlier in the song.
                start = (long) timestamp - offset;
                text = new StringBuilder();
            }
        }

        void characters(char[] chars, int at, int length, int depth) {
            if (text == null || depth != 4) return;
            int count = Math.min(length, remaining);
            text.append(chars, at, count);
            remaining -= count;
        }

        void end(String name, int depth) {
            if (text != null && depth == 4 && name.equals("line")) {
                String line = text.toString().trim();
                if (!line.isEmpty()) hasText = true;
                lines.add(new Line(line, start));
                text = null;
            } else if (lines != null && depth == 3 && name.equals("structuredLyrics")) {
                if (hasText && (timed || best.lines.isEmpty())) {
                    if (timed) lines.sort(Comparator.comparingLong(Line::startMs));
                    best = new SongLyrics(Collections.unmodifiableList(lines), timed);
                }
                lines = null;
            }
        }

        SongLyrics result() { return best; }

        private static int number(String value, int fallback) {
            if (value == null) return fallback;
            try {
                return Integer.parseInt(value);
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
    }
}
