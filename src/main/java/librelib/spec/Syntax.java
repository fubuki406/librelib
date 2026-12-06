package librelib.spec;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The spec mini-syntax (docs/architecture.md §7): durations, dates, working-hour ranges, week-day keys and links.
 * Pure Java: everything is checked here before ProjectLibre sees it, because ProjectLibre's own parsers
 * silently ignore some bad input (a negative duration keeps the old value).
 */
public final class Syntax {

    private Syntax() {}

    /** Thrown for a value that does not match the mini-syntax; the message says what is expected. */
    public static final class SyntaxException extends Exception {
        public SyntaxException(String message) {
            super(message);
        }
    }

    // ---------------------------------------------------------------- durations

    /** Duration units accepted in specs, with the text handed to ProjectLibre. */
    public enum Unit {
        MINUTES("min"), HOURS("h"), DAYS("d"), WEEKS("w"), MONTHS("mo");

        public final String text;

        Unit(String text) {
            this.text = text;
        }
    }

    /** A parsed duration such as {@code 4.75d} or {@code 5d?} (estimated). */
    public record Duration(double amount, Unit unit, boolean estimated) {

        /** ProjectLibre's input form, e.g. {@code 4.75d?}. */
        public String toProjectLibre() {
            return number(amount) + unit.text + (estimated ? "?" : "");
        }

        public boolean isZero() {
            return amount == 0;
        }
    }

    private static final Pattern DURATION =
            Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(min|h|d|w|mo)?\\s*(\\?)?");

    /** Largest accepted duration amount, whatever the unit (ProjectLibre misbehaves on huge values). */
    static final double MAX_AMOUNT = 100_000;

    /** {@code <number>[min|h|d|w|mo][?]}; no unit means days, {@code ?} marks the duration as estimated. */
    public static Duration duration(String text) throws SyntaxException {
        String s = text == null ? "" : text.strip().toLowerCase(Locale.ROOT);
        Matcher m = DURATION.matcher(s);
        if (!m.matches()) {
            throw new SyntaxException("bad duration \"" + text + "\": expected a number and a unit (min, h, d, w, mo),"
                    + " e.g. 2d, 4.75d, 16h, 1w, 0d (milestone); add ? for an estimate (5d?)");
        }
        double amount = Double.parseDouble(m.group(1));
        if (amount > MAX_AMOUNT) {
            throw new SyntaxException("duration \"" + text + "\" is too large");
        }
        Unit unit = m.group(2) == null ? Unit.DAYS : switch (m.group(2)) {
            case "min" -> Unit.MINUTES;
            case "h" -> Unit.HOURS;
            case "w" -> Unit.WEEKS;
            case "mo" -> Unit.MONTHS;
            default -> Unit.DAYS;
        };
        return new Duration(amount, unit, m.group(3) != null);
    }

    // ---------------------------------------------------------------- dates

    /** Default working start when only a date is given (ProjectLibre's default start time). */
    public static final LocalTime DEFAULT_START = LocalTime.of(8, 0);

    /** {@code 2026-10-06T08:00}, {@code 2026-10-06 08:00} or {@code 2026-10-06} (then {@code defaultTime}). */
    public static LocalDateTime dateTime(String text, LocalTime defaultTime) throws SyntaxException {
        String s = text == null ? "" : text.strip();
        try {
            if (s.length() == 10) {
                return LocalDate.parse(s).atTime(defaultTime);
            }
            return LocalDateTime.parse(s.replace(' ', 'T'));
        } catch (DateTimeParseException e) {
            throw new SyntaxException("bad date/time \"" + text + "\": expected YYYY-MM-DDTHH:MM or YYYY-MM-DD");
        }
    }

    /** {@code 2026-10-13}. */
    public static LocalDate date(String text) throws SyntaxException {
        try {
            return LocalDate.parse(text == null ? "" : text.strip());
        } catch (DateTimeParseException e) {
            throw new SyntaxException("bad date \"" + text + "\": expected YYYY-MM-DD");
        }
    }

    // ---------------------------------------------------------------- working hours

    /** One working interval in minutes after midnight; {@code end} may be 1440 (24:00). */
    public record Range(int startMinute, int endMinute) {
        @Override
        public String toString() {
            return hhmm(startMinute) + "-" + hhmm(endMinute);
        }
    }

    /** ProjectLibre keeps at most five intervals per day (the calendar dialog's five rows). */
    public static final int MAX_RANGES = 5;

    private static final Pattern RANGE = Pattern.compile("(\\d{1,2}):(\\d{2})\\s*-\\s*(\\d{1,2}):(\\d{2})");

    /** A day's working hours: {@code ["08:00-12:00", "13:00-17:00"]}, sorted and non-overlapping. */
    public static List<Range> hours(List<String> ranges) throws SyntaxException {
        List<Range> result = new ArrayList<>();
        for (String r : ranges) {
            Matcher m = RANGE.matcher(r == null ? "" : r.strip());
            if (!m.matches()) {
                throw new SyntaxException("bad working hours \"" + r + "\": expected HH:MM-HH:MM, e.g. 08:00-12:00");
            }
            int start = minute(m.group(1), m.group(2), r);
            int end = minute(m.group(3), m.group(4), r);
            if (end <= start) {
                throw new SyntaxException("working hours \"" + r + "\" end before they start");
            }
            if (!result.isEmpty() && start < result.get(result.size() - 1).endMinute()) {
                throw new SyntaxException("working hours must be in order and must not overlap: \"" + r + "\"");
            }
            result.add(new Range(start, end));
        }
        if (result.size() > MAX_RANGES) {
            throw new SyntaxException("at most " + MAX_RANGES + " working-hour ranges per day");
        }
        return result;
    }

    private static int minute(String h, String m, String whole) throws SyntaxException {
        int hour = Integer.parseInt(h);
        int min = Integer.parseInt(m);
        if (min > 59 || hour > 24 || (hour == 24 && min != 0)) {
            throw new SyntaxException("bad time in \"" + whole + "\"");
        }
        return hour * 60 + min;
    }

    public static String hhmm(int minuteOfDay) {
        return String.format(Locale.ROOT, "%02d:%02d", minuteOfDay / 60, minuteOfDay % 60);
    }

    // ---------------------------------------------------------------- week days

    private static final List<String> DAY_KEYS = List.of("mon", "tue", "wed", "thu", "fri", "sat", "sun");

    /** Spec key of a day: mon … sun. */
    public static String dayKey(DayOfWeek d) {
        return DAY_KEYS.get(d.getValue() - 1);
    }

    /** {@code sat}, {@code mon-fri} or a comma list {@code mon,wed}. */
    public static Set<DayOfWeek> days(String key) throws SyntaxException {
        Set<DayOfWeek> result = EnumSet.noneOf(DayOfWeek.class);
        for (String part : key.toLowerCase(Locale.ROOT).split(",")) {
            String p = part.strip();
            int dash = p.indexOf('-');
            if (dash > 0) {
                int from = dayIndex(p.substring(0, dash).strip(), key);
                int to = dayIndex(p.substring(dash + 1).strip(), key);
                if (to < from) {
                    throw new SyntaxException("bad day range \"" + key + "\": use mon-fri order");
                }
                for (int i = from; i <= to; i++) {
                    result.add(DayOfWeek.of(i + 1));
                }
            } else {
                result.add(DayOfWeek.of(dayIndex(p, key) + 1));
            }
        }
        return result;
    }

    private static int dayIndex(String s, String whole) throws SyntaxException {
        int i = DAY_KEYS.indexOf(s);
        if (i < 0) {
            throw new SyntaxException("bad week day \"" + whole + "\": use mon, tue, wed, thu, fri, sat, sun,"
                    + " a range like mon-fri or a list like mon,wed");
        }
        return i;
    }

    /** True for a week/exception value that means "non-working": an empty list or {@code off}. */
    public static boolean isOff(List<String> hours) {
        return hours.isEmpty() || (hours.size() == 1 && "off".equalsIgnoreCase(hours.get(0).strip()));
    }

    // ---------------------------------------------------------------- links

    /** Dependency types, as ProjectLibre writes them. */
    public enum LinkType { FS, SS, FF, SF }

    /**
     * A predecessor: {@code ref}, type, and an optional signed lag ({@code +2d}, {@code -1d}, or a share of the
     * predecessor's duration: {@code +50%}).
     */
    public record Link(String ref, LinkType type, String lag) {

        /** ProjectLibre's predecessor text for a task with row id {@code id}, e.g. {@code 3SS+2d}. */
        public String toProjectLibre(long id) {
            if (type == LinkType.FS && lag == null) {
                return String.valueOf(id);
            }
            return id + type.name() + (lag == null ? "" : lag);
        }
    }

    private static final String LAG = "[+-]\\s*\\d+(?:\\.\\d+)?\\s*(?:min|h|d|w|mo|%)?";
    private static final Pattern ID_LINK =
            Pattern.compile("(#\\d+)\\s*(FS|SS|FF|SF)?\\s*(" + LAG + ")?", Pattern.CASE_INSENSITIVE);
    private static final Pattern REF_LINK =
            Pattern.compile("(.+?)\\s+(?:(FS|SS|FF|SF)\\s*(" + LAG + ")?|(" + LAG + "))", Pattern.CASE_INSENSITIVE);
    private static final Pattern LOOKS_LIKE_BAD_SUFFIX =
            Pattern.compile(".*\\s(?:(?:FS|SS|FF|SF)\\S+|[+-]\\S*)", Pattern.CASE_INSENSITIVE);

    /**
     * {@code <ref> [FS|SS|FF|SF][+|-<lag>]}, e.g. {@code req}, {@code req SS+2d}, {@code params FS-1d},
     * {@code req +1d} (FS with lag), {@code req SS+50%} (half of req's duration), {@code #3FF}. A space separates
     * the ref from the type/lag, because names may contain spaces.
     */
    public static Link link(String text) throws SyntaxException {
        String s = text == null ? "" : text.strip();
        if (s.isEmpty()) {
            throw new SyntaxException("empty predecessor");
        }
        Matcher id = ID_LINK.matcher(s);
        if (id.matches()) {
            return new Link(id.group(1), linkType(id.group(2)), lag(id.group(3)));
        }
        Matcher m = REF_LINK.matcher(s);
        if (m.matches()) {
            String lag = m.group(3) != null ? m.group(3) : m.group(4);
            return new Link(m.group(1).strip(), linkType(m.group(2)), lag(lag));
        }
        if (LOOKS_LIKE_BAD_SUFFIX.matcher(s).matches()) {
            throw new SyntaxException("bad predecessor \"" + text
                    + "\": expected <ref> [FS|SS|FF|SF][+|-<lag>], e.g. req, req SS+2d, req FS-1d, req +1d,"
                    + " req SS+50%");
        }
        return new Link(s, LinkType.FS, null);
    }

    private static LinkType linkType(String s) {
        return s == null ? LinkType.FS : LinkType.valueOf(s.toUpperCase(Locale.ROOT));
    }

    private static String lag(String s) {
        return s == null ? null : s.replaceAll("\\s", "").toLowerCase(Locale.ROOT);
    }

    // ---------------------------------------------------------------- resources (M4)

    /**
     * A rate: an amount per time unit (work resources: {@code 550/h}) or per unit of material ({@code unit == null}).
     */
    public record Rate(double amount, Unit unit) {

        /** ProjectLibre's input form: {@code 550/h}, {@code 4400/d}, or a bare number for material. */
        public String toProjectLibre() {
            return number(amount) + (unit == null ? "" : "/" + unit.text);
        }
    }

    private static final Pattern RATE =
            Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(?:/\\s*(min|h|d|w|mo))?");

    /** Largest accepted money amount (rates, costs). */
    static final double MAX_MONEY = 1e12;

    /**
     * {@code 550/h}, {@code 4400/d}, {@code 550} (work: per hour). Material rates are a price per unit and take no
     * time unit. A bare number is never handed to ProjectLibre for a work resource: it would read it per millisecond.
     */
    public static Rate rate(String text, boolean material) throws SyntaxException {
        String s = text == null ? "" : text.strip().toLowerCase(Locale.ROOT);
        Matcher m = RATE.matcher(s);
        if (!m.matches()) {
            throw new SyntaxException("bad rate \"" + text + "\": expected "
                    + (material ? "a price per unit, e.g. 120" : "an amount per time unit, e.g. 550/h, 4400/d (min, h,"
                    + " d, w, mo; no unit = per hour)"));
        }
        double amount = Double.parseDouble(m.group(1));
        if (amount > MAX_MONEY) {
            throw new SyntaxException("rate \"" + text + "\" is too large");
        }
        if (material) {
            if (m.group(2) != null) {
                throw new SyntaxException("bad rate \"" + text + "\": a material resource's rate is a price per unit"
                        + " (e.g. 120), without a time unit");
            }
            return new Rate(amount, null);
        }
        Unit unit = m.group(2) == null ? Unit.HOURS : switch (m.group(2)) {
            case "min" -> Unit.MINUTES;
            case "d" -> Unit.DAYS;
            case "w" -> Unit.WEEKS;
            case "mo" -> Unit.MONTHS;
            default -> Unit.HOURS;
        };
        return new Rate(amount, unit);
    }

    /** A money amount (cost per use, fixed cost): not negative, not absurdly large. */
    public static void money(Double value) throws SyntaxException {
        if (value == null) {
            return;
        }
        if (value.isNaN() || value < 0) {
            throw new SyntaxException("must not be negative");
        }
        if (value > MAX_MONEY) {
            throw new SyntaxException("is too large");
        }
    }

    private static final Pattern PERCENT = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*%");

    /** Largest accepted units: 1000 workers (100 000 %) or 1 000 000 pieces of material. */
    static final double MAX_UNITS = 1_000_000;
    static final double MAX_PERCENT = 100_000;

    /** {@code 50%} → 0.5. Must be greater than 0. */
    public static double percent(String text) throws SyntaxException {
        Matcher m = PERCENT.matcher(text == null ? "" : text.strip());
        if (!m.matches()) {
            throw new SyntaxException("bad units \"" + text + "\": expected a percentage, e.g. 100%, 50%, 200%");
        }
        double v = Double.parseDouble(m.group(1)) / 100;
        if (v <= 0 || v > MAX_PERCENT / 100) {
            throw new SyntaxException("units \"" + text + "\" must be greater than 0% and at most "
                    + number(MAX_PERCENT) + "%");
        }
        return v;
    }

    /**
     * An assignment as written: {@code ba}, {@code ba 50%} (work units), {@code kit 2} (material quantity). The units
     * are the last word if it is a number (with or without {@code %}); {@code amount} is null if none is given.
     * Resource names may contain spaces, so callers first try the whole text as a ref ({@link #assignmentParts}).
     */
    public record Assignment(String ref, Double amount, boolean percent) {}

    private static final Pattern ASSIGNMENT = Pattern.compile("(.+?)\\s+(\\d+(?:\\.\\d+)?)\\s*(%)?");

    /** Splits {@code <ref> [units]}; never fails, the units are checked against the resource type later. */
    public static Assignment assignmentParts(String text) {
        String s = text == null ? "" : text.strip();
        Matcher m = ASSIGNMENT.matcher(s);
        if (m.matches()) {
            return new Assignment(m.group(1).strip(), Double.parseDouble(m.group(2)), m.group(3) != null);
        }
        return new Assignment(s, null, false);
    }

    /**
     * The units ProjectLibre gets for an assignment: work resources a fraction ({@code 50%} → 0.5, default 1 =
     * 100 %), material resources a quantity ({@code 2}, default 1).
     */
    public static double assignmentUnits(Assignment a, boolean material) throws SyntaxException {
        if (a.amount() == null) {
            return 1;
        }
        if (material) {
            if (a.percent()) {
                throw new SyntaxException("a material resource is assigned by quantity, e.g. \"" + a.ref()
                        + " 2\", not a percentage");
            }
            if (a.amount() <= 0 || a.amount() > MAX_UNITS) {
                throw new SyntaxException("quantity must be greater than 0 and at most " + number(MAX_UNITS));
            }
            return a.amount();
        }
        if (!a.percent()) {
            throw new SyntaxException("a work resource is assigned in percent, e.g. \"" + a.ref() + " 50%\""
                    + " (100% = full time)");
        }
        return percent(number(a.amount()) + "%");
    }

    /** {@code work} | {@code material} → ProjectLibre's option text. */
    public static String resourceType(String text) throws SyntaxException {
        return option(text, "resource type", List.of("work", "material"), List.of("Work", "Material"));
    }

    /** {@code prorated} | {@code start} | {@code end} → ProjectLibre's option text (Accrue At). */
    public static String accrual(String text) throws SyntaxException {
        return option(text, "accrual", List.of("start", "end", "prorated"), List.of("Start", "End", "Prorated"));
    }

    /** {@code fixed_units} | {@code fixed_duration} | {@code fixed_work} → ProjectLibre's option text. */
    public static String taskType(String text) throws SyntaxException {
        return option(text, "task type", List.of("fixed_units", "fixed_duration", "fixed_work"),
                List.of("Fixed Units", "Fixed Duration", "Fixed Work"));
    }

    private static String option(String text, String what, List<String> keys, List<String> projectLibre)
            throws SyntaxException {
        String s = text == null ? "" : text.strip().toLowerCase(Locale.ROOT).replace(' ', '_').replace('-', '_');
        int i = keys.indexOf(s);
        if (i < 0) {
            throw new SyntaxException("bad " + what + " \"" + text + "\": use one of " + String.join(", ", keys));
        }
        return projectLibre.get(i);
    }

    // ---------------------------------------------------------------- tracking (M7)

    /** The constraint types in spec form, in ProjectLibre's order (its option values 0 … 7). */
    public static final List<String> CONSTRAINT_TYPES = List.of("asap", "alap", "must_start_on", "must_finish_on",
            "start_no_earlier_than", "start_no_later_than", "finish_no_earlier_than", "finish_no_later_than");

    /** ProjectLibre's names of the constraint types (the Task Information dialog, en_US). */
    public static final List<String> CONSTRAINT_NAMES = List.of("As Soon As Possible", "As Late As Possible",
            "Must Start On", "Must Finish On", "Start No Earlier Than", "Start No Later Than", "Finish No Earlier Than",
            "Finish No Later Than");

    private static final List<String> CONSTRAINT_SHORT = List.of("asap", "alap", "mso", "mfo", "snet", "snlt", "fnet",
            "fnlt");

    /**
     * A constraint type: {@code must_start_on} (or ProjectLibre's abbreviation {@code mso}, or its name
     * {@code Must Start On}) → its index in {@link #CONSTRAINT_TYPES}.
     */
    public static int constraintType(String text) throws SyntaxException {
        String s = text == null ? "" : text.strip().toLowerCase(Locale.ROOT).replace(' ', '_').replace('-', '_');
        int i = CONSTRAINT_TYPES.indexOf(s);
        if (i < 0) {
            i = CONSTRAINT_SHORT.indexOf(s);
        }
        if (i < 0) {
            throw new SyntaxException("bad constraint type \"" + text + "\": use one of "
                    + String.join(", ", CONSTRAINT_TYPES) + " (or " + String.join(", ", CONSTRAINT_SHORT) + ")");
        }
        return i;
    }

    /** True for the types that need a date (all but asap and alap). */
    public static boolean constraintNeedsDate(int type) {
        return type >= 2;
    }

    /** A date alone means the start of the working day for start constraints, its end for finish constraints. */
    public static LocalDateTime constraintDate(String text, int type) throws SyntaxException {
        boolean finish = type == 3 || type == 6 || type == 7;
        return dateTime(text, finish ? DEFAULT_FINISH : DEFAULT_START);
    }

    /** The end of a standard working day: what a finish date without a time means. */
    public static final LocalTime DEFAULT_FINISH = LocalTime.of(17, 0);

    private static final Pattern PERCENT_COMPLETE = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*%?");

    /** % complete: {@code 50}, {@code 50%}, {@code 33.5%}, from 0 to 100 → a fraction (0.5). */
    public static double percentComplete(String text) throws SyntaxException {
        Matcher m = PERCENT_COMPLETE.matcher(text == null ? "" : text.strip());
        if (!m.matches()) {
            throw new SyntaxException("bad % complete \"" + text
                    + "\": expected a number from 0 to 100, e.g. 50 or 50%");
        }
        double v = Double.parseDouble(m.group(1));
        if (v > 100) {
            throw new SyntaxException("% complete \"" + text + "\" must be at most 100");
        }
        return v / 100;
    }

    // ---------------------------------------------------------------- keys

    private static final Pattern KEY = Pattern.compile("[\\p{L}\\p{N}_.\\-]+");

    /** Keys are single words: letters, digits, {@code _ . -}; they cannot start with {@code #}. */
    public static boolean isValidKey(String key) {
        return key != null && KEY.matcher(key).matches();
    }

    /** A number without a needless fraction: 8, 4.75. */
    public static String number(double d) {
        if (d == Math.rint(d)) {
            return String.valueOf((long) d);
        }
        String s = String.format(Locale.ROOT, "%.6f", d);
        return s.replaceAll("0+$", "").replaceAll("\\.$", "");
    }
}
