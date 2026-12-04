package es.mmusic.android;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public final class MMusicStreamRetrySmoke {
    public static void main(String[] args) {
        long now = Instant.parse("2026-12-04T07:00:00Z").toEpochMilli();
        require(StreamRetry.serverBusy(429) && StreamRetry.serverBusy(503)
                && !StreamRetry.serverBusy(404) && !StreamRetry.serverBusy(401), "status classification");
        require(StreamRetry.delay(1, Map.of(), now) == 1_000 && StreamRetry.delay(3, Map.of(), now) == 4_000,
                "backoff without a header");
        require(StreamRetry.delay(4, Map.of(), now) == StreamRetry.STOP, "bounded retry count");
        require(StreamRetry.delay(1, Map.of("rEtRy-aFtEr", List.of(" 2 ")), now) == 2_000, "seconds and header casing");
        require(StreamRetry.delay(2, Map.of("Retry-After", List.of("0", "bogus")), now) == 2_000,
                "backoff after zero or an invalid value");
        require(StreamRetry.delay(1, Map.of("Retry-After", List.of("30")), now) == 30_000, "wait ceiling");
        require(StreamRetry.delay(1, Map.of("Retry-After", List.of("2", "31")), now) == StreamRetry.STOP
                && StreamRetry.delay(1, Map.of("Retry-After", List.of("9999999999999999999999")), now) == StreamRetry.STOP,
                "stop rather than retry before the requested time");
        for (String date : List.of("Fri, 04 Dec 2026 07:00:09 GMT",
                "Friday, 04-Dec-26 07:00:09 GMT", "Fri Dec  4 07:00:09 2026")) {
            require(StreamRetry.delay(1, Map.of("Retry-After", List.of(date)), now) == 9_000, "date format: " + date);
        }
        require(StreamRetry.delay(1, Map.of("Retry-After", List.of("Fri, 04 Dec 2026 06:59:55 GMT")), now) == 1_000,
                "elapsed deadline falls back to backoff");
        System.out.println("OK — stream retries honor Retry-After and cap attempts.");
    }

    private static void require(boolean valid, String label) {
        if (!valid) throw new AssertionError(label);
    }
}
