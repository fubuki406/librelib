package librelib.spec;

import java.util.List;

/**
 * A dated calendar exception: a non-working day or day range, or different working hours on those days.
 *
 * @param date    the (first) day, {@code 2026-10-13}
 * @param to      optional last day of a range (inclusive)
 * @param hours   working hours on those days, e.g. {@code ["08:00-12:00", "13:00-16:00"]}; {@code []} or {@code off}
 *                means non-working
 * @param working {@code false} = non-working; the default is working when {@code hours} are given
 * @param reset   change sets only (M5): {@code true} removes the exception, so the days follow the calendar's week
 *                again (the calendar dialog's "Use default")
 */
public record CalendarExceptionSpec(String date, String to, List<String> hours, Boolean working, Boolean reset) {

    public CalendarExceptionSpec(String date, String to, List<String> hours, Boolean working) {
        this(date, to, hours, working, null);
    }
}
