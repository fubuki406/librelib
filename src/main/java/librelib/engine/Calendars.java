package librelib.engine;

import com.projectlibre1.pm.calendar.CalendarService;
import com.projectlibre1.pm.calendar.DayDescriptor;
import com.projectlibre1.pm.calendar.InvalidCalendarException;
import com.projectlibre1.pm.calendar.WorkDay;
import com.projectlibre1.pm.calendar.WorkRange;
import com.projectlibre1.pm.calendar.WorkRangeException;
import com.projectlibre1.pm.calendar.WorkingCalendar;
import com.projectlibre1.pm.calendar.WorkingHours;
import librelib.report.Snapshot;
import librelib.spec.Syntax;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Base calendars through ProjectLibre's {@code CalendarService}, the path the Change Working Calendar dialog uses.
 *
 * <p>ProjectLibre keeps base calendars in a JVM-wide registry, and the built-in "Standard" is shared by every project
 * in the JVM. librelib never edits the shared instances: a project gets its own copy (like a file read from disk
 * does), so several projects in one JVM (tests, a future server) cannot affect each other.
 */
public final class Calendars {

    private static final long MINUTE = 60_000L;
    private static final long DAY = 24 * 60 * MINUTE;

    private Calendars() {}

    /** Fixed ids of ProjectLibre's built-in calendars, and the static factories that create them. */
    private static final Map<String, Integer> BUILTIN_IDS = Map.of("Standard", 1, "24 Hours", 2, "Night Shift", 3);
    private static final Map<String, String> BUILTIN_FACTORIES = Map.of(
            "Standard", "getDefaultInstance", "24 Hours", "get24HoursInstance", "Night Shift", "getNightShiftInstance");

    /**
     * A built-in base calendar by its en_US name (Standard, 24 Hours, Night Shift), or null. Usually found in the
     * registry by its fixed id. When a file with a calendar of the same name was read before the built-ins were
     * created, the registry holds the file's name instead and ProjectLibre never registers its own (D45); the
     * instance then comes from ProjectLibre's factory.
     */
    public static WorkingCalendar builtin(String name) {
        Integer id = BUILTIN_IDS.get(name);
        if (id == null) {
            return null;
        }
        CalendarService service = CalendarService.getInstance();
        WorkingCalendar standard = service.getDefaultInstance(); // creates Standard, 24 Hours and Night Shift
        if (id == 1) {
            return standard;
        }
        for (Object o : service.getBaseCalendars()) {
            WorkingCalendar c = (WorkingCalendar) o;
            if (c.getFixedId() == id) {
                return c;
            }
        }
        try {
            java.lang.reflect.Method m = WorkingCalendar.class.getDeclaredMethod(BUILTIN_FACTORIES.get(name));
            m.setAccessible(true);
            return (WorkingCalendar) m.invoke(null);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    /** A new base calendar with the days of {@code source} (Change Working Calendar &gt; New… &gt; copy of). */
    public static WorkingCalendar copy(WorkingCalendar source, String name) {
        WorkingCalendar c = CalendarService.getInstance().makeScratchCopy(source);
        c.setName(name);
        return c;
    }

    /**
     * Registers a new named base calendar in the JVM-wide registry (as the New… dialog does), replacing an earlier
     * one of the same name that is not built in.
     */
    public static void register(WorkingCalendar calendar) {
        CalendarService service = CalendarService.getInstance();
        service.getDefaultInstance();
        for (Iterator<?> it = service.getBaseCalendars().iterator(); it.hasNext(); ) {
            WorkingCalendar c = (WorkingCalendar) it.next();
            if (c != calendar && calendar.getName().equals(c.getName()) && c.getFixedId() == 0) {
                it.remove();
            }
        }
        service.add(calendar);
    }

    /** ProjectLibre's day number (java.util.Calendar: SUNDAY = 1 … SATURDAY = 7). */
    static int dayNum(DayOfWeek d) {
        return d.getValue() % 7 + 1;
    }

    /** Sets week days to the given hours, or non-working when {@code hours} is null. */
    public static void setWeekDays(WorkingCalendar c, Set<DayOfWeek> days, List<Syntax.Range> hours)
            throws EngineException {
        CalendarService service = CalendarService.getInstance();
        try {
            for (DayOfWeek d : days) {
                if (hours == null) {
                    service.setWeekDayNonWorking(c, dayNum(d));
                } else {
                    service.setWeekDayWorkingHours(c, dayNum(d), workingHours(hours));
                }
            }
        } catch (InvalidCalendarException | WorkRangeException e) {
            throw new EngineException(e.getMessage(), e);
        }
    }

    /** Sets dated exceptions from {@code from} to {@code to} (inclusive); non-working when {@code hours} is null. */
    public static void setDays(WorkingCalendar c, LocalDate from, LocalDate to, List<Syntax.Range> hours)
            throws EngineException {
        CalendarService service = CalendarService.getInstance();
        try {
            for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
                long day = Times.toMillis(d);
                if (hours == null) {
                    service.setDayNonWorking(c, day);
                } else {
                    service.setDayWorkingHours(c, day, workingHours(hours));
                }
            }
        } catch (WorkRangeException e) {
            throw new EngineException(e.getMessage(), e);
        }
    }

    /** Removes dated exceptions from {@code from} to {@code to}: the days follow the week again ("Use default"). */
    public static void resetDays(WorkingCalendar c, LocalDate from, LocalDate to) {
        CalendarService service = CalendarService.getInstance();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            service.makeDefaultDay(c, Times.toMillis(d));
        }
    }

    /** Recomputes everything that uses the calendar (the dialog's OK button). */
    public static void saveAndUpdate(WorkingCalendar c) {
        CalendarService.getInstance().saveAndUpdate(c);
    }

    /**
     * {@link #saveAndUpdate} reaches the project, not the resources: a resource's own calendar and its assignments'
     * calendars (task ∩ resource) keep the days of the base calendar they cached. They are cleared here for every
     * resource based on one of {@code edited}, so the session schedules as the saved file will after a re-open (D48).
     */
    public static void invalidateResources(List<com.projectlibre1.pm.resource.Resource> resources,
                                           List<com.projectlibre1.pm.task.Task> tasks,
                                           java.util.Collection<WorkingCalendar> edited) {
        Set<com.projectlibre1.pm.resource.Resource> affected = new java.util.HashSet<>();
        for (com.projectlibre1.pm.resource.Resource r : resources) {
            if (edited.contains(r.getBaseCalendar())) {
                affected.add(r);
                if (r.getWorkCalendar() instanceof WorkingCalendar own && !own.isBaseCalendar()) {
                    own.invalidate();
                }
                ((com.projectlibre1.pm.resource.ResourceImpl) r).invalidateCalendar();
            }
        }
        for (com.projectlibre1.pm.task.Task t : tasks) {
            if (t instanceof com.projectlibre1.pm.task.NormalTask nt) {
                for (com.projectlibre1.pm.assignment.Assignment a : Resources.assignments(nt)) {
                    if (affected.contains(a.getResource())) {
                        a.invalidateAssignmentCalendar();
                    }
                }
            }
        }
    }

    static WorkingHours workingHours(List<Syntax.Range> ranges) throws WorkRangeException {
        WorkingHours wh = new WorkingHours();
        for (int i = 0; i < ranges.size(); i++) {
            Syntax.Range r = ranges.get(i);
            // ProjectLibre reads an end at midnight as "midnight of the next day"
            long end = r.endMinute() == 24 * 60 ? 0 : r.endMinute() * MINUTE;
            wh.setInterval(i, r.startMinute() * MINUTE, end);
        }
        return wh;
    }

    // ---------------------------------------------------------------- reading

    /** Week days, mon … sun → working ranges ({@code []} = non-working). */
    public static Map<String, List<String>> week(WorkingCalendar c) {
        Map<String, List<String>> week = new LinkedHashMap<>();
        CalendarService service = CalendarService.getInstance();
        for (DayOfWeek d : DayOfWeek.values()) {
            DayDescriptor day = service.getWeekDay(c, dayNum(d));
            week.put(Syntax.dayKey(d), day == null || !day.isWorking() ? List.of() : ranges(day.getWorkingHours()));
        }
        return week;
    }

    /** The calendar's own dated exceptions, in date order. */
    public static List<Snapshot.CalendarException> exceptions(WorkingCalendar c) {
        List<Snapshot.CalendarException> result = new ArrayList<>();
        WorkDay[] days = c.getExceptionDays();
        if (days == null) {
            return result;
        }
        for (WorkDay d : days) {
            if (d == null) {
                continue;
            }
            LocalDate from = Times.fromMillis(d.getStart()).toLocalDate();
            LocalDate to = Times.fromMillis(d.getEnd()).toLocalDate();
            boolean artifact = d.getStart() % DAY != 0;
            result.add(new Snapshot.CalendarException(
                    from.toString(),
                    to.isAfter(from) ? to.toString() : null,
                    d.isWorking(),
                    d.isWorking() ? ranges(d.getWorkingHours()) : List.of(),
                    artifact ? Boolean.TRUE : null));
        }
        result.sort((a, b) -> a.date().compareTo(b.date()));
        return result;
    }

    private static List<String> ranges(WorkingHours wh) {
        List<String> result = new ArrayList<>();
        if (wh == null) {
            return result;
        }
        for (Object o : wh.getIntervals()) {
            if (o instanceof WorkRange r) {
                int start = (int) (r.getStart() % DAY / MINUTE);
                long endMs = r.getEnd() - (r.getStart() - r.getStart() % DAY);
                int end = (int) Math.min(24 * 60, endMs / MINUTE);
                result.add(new Syntax.Range(start, end).toString());
            }
        }
        return result;
    }
}
