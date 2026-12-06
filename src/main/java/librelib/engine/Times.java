package librelib.engine;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/**
 * Wall-clock date/time ↔ ProjectLibre millis.
 *
 * <p>ProjectLibre stores times as millis interpreted in GMT: 2026-10-06 08:00 in the GUI is the instant
 * 2026-10-06T08:00Z, regardless of the machine's zone. Calendar days start at 00:00 GMT.
 */
public final class Times {

    public static final DateTimeFormatter DISPLAY = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private Times() {}

    public static long toMillis(LocalDateTime wallClock) {
        return wallClock.toInstant(ZoneOffset.UTC).toEpochMilli();
    }

    public static long toMillis(LocalDate day) {
        return toMillis(day.atStartOfDay());
    }

    public static LocalDateTime fromMillis(long millis) {
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneOffset.UTC);
    }

    public static String format(long millis) {
        return DISPLAY.format(fromMillis(millis));
    }
}
