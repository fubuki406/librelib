package librelib.spec;

import java.util.List;
import java.util.Map;

/**
 * Calendar options of the project and edits to the project's base calendar.
 *
 * @param name           the base calendar the project uses: {@code Standard} (default), {@code 24 Hours},
 *                       {@code Night Shift} or a name from {@code calendars}
 * @param hoursPerDay    "Hours per day" option (default 8): what {@code 1d} means
 * @param hoursPerWeek   "Hours per week" option (default 40): what {@code 1w} means
 * @param daysPerMonth   "Days per month" option (default 20): what {@code 1mo} means
 * @param week           week-day overrides of the project calendar, e.g. {@code sat: ["08:00-12:00"]}, {@code sun: off}
 * @param exceptions     dated exceptions of the project calendar (short days, holidays)
 */
public record CalendarSpec(
        String name,
        Double hoursPerDay,
        Double hoursPerWeek,
        Double daysPerMonth,
        Map<String, List<String>> week,
        List<CalendarExceptionSpec> exceptions) {

    public CalendarSpec {
        week = week == null ? Map.of() : week;
        exceptions = exceptions == null ? List.of() : List.copyOf(exceptions);
    }
}
