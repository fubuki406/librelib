package librelib.spec;

import java.util.List;
import java.util.Map;

/**
 * A new named base calendar (Change Working Calendar &gt; New…).
 *
 * @param name       unique name; not one of the built-in calendars
 * @param copyOf     calendar to copy: {@code Standard} (default), {@code 24 Hours}, {@code Night Shift} or a calendar
 *                   listed earlier
 * @param week       week-day overrides, e.g. {@code sat: ["08:00-12:00"]}, {@code mon-fri: ["14:00-18:00"]}
 * @param exceptions dated exceptions
 */
public record BaseCalendarSpec(
        String name,
        String copyOf,
        Map<String, List<String>> week,
        List<CalendarExceptionSpec> exceptions) {

    public BaseCalendarSpec {
        week = week == null ? Map.of() : week;
        exceptions = exceptions == null ? List.of() : List.copyOf(exceptions);
    }
}
