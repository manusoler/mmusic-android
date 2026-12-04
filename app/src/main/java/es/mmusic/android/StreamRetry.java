package es.mmusic.android;

import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

final class StreamRetry {
    static final long STOP = -1;
    private static final long MAX_WAIT_MS = 30_000;
    private static final String[] HTTP_DATES = {
            "EEE, dd MMM yyyy HH:mm:ss 'GMT'", "EEEE, dd-MMM-yy HH:mm:ss 'GMT'", "EEE MMM d HH:mm:ss yyyy"
    };

    private StreamRetry() {}

    static boolean serverBusy(int status) {
        return status == 429 || status == 503;
    }

    static long delay(int consecutiveErrors, Map<String, List<String>> headers, long now) {
        if (consecutiveErrors < 1 || consecutiveErrors > 3) return STOP;
        long backoff = 1_000L << (consecutiveErrors - 1);
        long requested = 0;
        for (var header : headers.entrySet()) {
            if (!"Retry-After".equalsIgnoreCase(header.getKey()) || header.getValue() == null) continue;
            for (String value : header.getValue()) {
                if (value != null) requested = Math.max(requested, retryAfter(value.trim(), now));
            }
        }
        return requested > MAX_WAIT_MS ? STOP : Math.max(backoff, requested);
    }

    private static long retryAfter(String value, long now) {
        if (value.isEmpty()) return 0;
        if (value.chars().allMatch(c -> c >= '0' && c <= '9')) {
            long seconds = 0;
            for (int i = 0; i < value.length(); i++) {
                seconds = seconds * 10 + value.charAt(i) - '0';
                if (seconds > MAX_WAIT_MS / 1_000) return MAX_WAIT_MS + 1;
            }
            return seconds * 1_000;
        }
        TimeZone utc = TimeZone.getTimeZone("GMT");
        Calendar oldest = Calendar.getInstance(utc);
        oldest.setTimeInMillis(now);
        oldest.add(Calendar.YEAR, -50);
        Date firstTwoDigitYear = oldest.getTime();
        for (String pattern : HTTP_DATES) {
            SimpleDateFormat parser = new SimpleDateFormat(pattern, Locale.US);
            parser.setTimeZone(utc);
            parser.setLenient(false);
            parser.set2DigitYearStart(firstTwoDigitYear);
            ParsePosition position = new ParsePosition(0);
            Date date = parser.parse(value, position);
            if (date != null && position.getIndex() == value.length()) return Math.max(0, date.getTime() - now);
        }
        return 0;
    }
}
