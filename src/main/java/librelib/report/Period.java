package librelib.report;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The periods of a usage table or resource chart: days, weeks (Monday to Sunday) or calendar months. */
public enum Period {
    day, week, month;

    /** Ranges up to this many days are shown by day when no period is given ({@link #auto}). */
    public static final int AUTO_DAYS = 120;
    /** … and up to this many by week; longer ones by month. */
    public static final int AUTO_WEEKS_DAYS = 2 * 366;

    /** The first day of the period that contains {@code d}. */
    public LocalDate start(LocalDate d) {
        return switch (this) {
            case day -> d;
            case week -> d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            case month -> d.withDayOfMonth(1);
        };
    }

    /** The first day of the next period. */
    public LocalDate next(LocalDate start) {
        return switch (this) {
            case day -> start.plusDays(1);
            case week -> start.plusWeeks(1);
            case month -> start.plusMonths(1);
        };
    }

    /** First days of the periods that cover {@code from} … {@code to} (both inclusive). */
    public List<LocalDate> starts(LocalDate from, LocalDate to) {
        List<LocalDate> result = new ArrayList<>();
        for (LocalDate d = start(from); !d.isAfter(to); d = next(d)) {
            result.add(d);
        }
        return result;
    }

    /** Day for short ranges, week for up to two years, month beyond. */
    public static Period auto(LocalDate from, LocalDate to) {
        long days = ChronoUnit.DAYS.between(from, to) + 1;
        return days <= AUTO_DAYS ? day : days <= AUTO_WEEKS_DAYS ? week : month;
    }

    public static Period parse(String text) {
        String s = text.trim().toLowerCase(Locale.ROOT);
        for (Period p : values()) {
            if (p.name().equals(s) || (p.name() + "s").equals(s)) {
                return p;
            }
        }
        throw new IllegalArgumentException("unknown period \"" + text + "\"; use day, week or month");
    }
}
