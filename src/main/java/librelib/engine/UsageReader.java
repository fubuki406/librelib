package librelib.engine;

import com.projectlibre1.pm.assignment.Assignment;
import com.projectlibre1.pm.calendar.WorkCalendar;
import com.projectlibre1.pm.resource.Resource;
import com.projectlibre1.pm.task.NormalTask;
import com.projectlibre1.pm.task.Project;
import com.projectlibre1.pm.task.Task;
import librelib.report.Overallocations;
import librelib.report.Period;
import librelib.report.Usage;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Reads timephased work out of a session: ProjectLibre's Resource Usage and Task Usage views, and the over-allocations
 * of work resources (docs/decisions.md D51).
 *
 * <p>Work per period is ProjectLibre's own {@code work(start, end)} of each assignment (the values its usage views
 * show). What a resource can work in a period is computed as ProjectLibre's histogram does
 * ({@code ResourceAvailabilityFunctor}): max units × the working time of the resource's calendar.
 *
 * <p>Over-allocation is checked day by day. A day is over-allocated when the resource's load at some time of the day
 * exceeds its max units. The load is measured hour by hour on days where two or more assignments work or the day's
 * work exceeds what is available; on other days it is the units of the one assignment working.
 */
public final class UsageReader {

    private static final double HOUR = 3_600_000d;
    private static final long DAY_MS = 24 * 3_600_000L;
    /** Rounding tolerance: one minute of work. */
    private static final double EPSILON_HOURS = 1 / 60d;

    /**
     * @param by              the periods; null = {@link Period#auto} for the range
     * @param from            first day; null = the project start
     * @param to              last day; null = the project finish
     * @param tasks           also read Task Usage
     * @param overallocations also find over-allocations (day by day, whatever {@code by} is)
     */
    public record Options(Period by, LocalDate from, LocalDate to, boolean tasks, boolean overallocations) {
        public static Options of(Period by) {
            return new Options(by, null, null, true, true);
        }
    }

    private UsageReader() {}

    public static Usage read(PodSession session, Options o) {
        session.activate();
        Project p = session.project();
        LocalDate from = o.from() != null ? o.from() : Times.fromMillis(p.getStart()).toLocalDate();
        LocalDate to = o.to() != null ? o.to() : lastDay(p.getEnd());
        if (to.isBefore(from)) {
            to = from;
        }
        Period by = o.by() != null ? o.by() : Period.auto(from, to);
        List<LocalDate> starts = by.starts(from, to);
        long[] edges = new long[starts.size() + 1];
        for (int i = 0; i < starts.size(); i++) {
            edges[i] = Times.toMillis(starts.get(i));
        }
        edges[starts.size()] = Times.toMillis(by.next(starts.get(starts.size() - 1)));

        List<Usage.ResourceUsage> resources = new ArrayList<>();
        List<Usage.Overallocation> overallocations = o.overallocations() ? new ArrayList<>() : null;
        LocalDate first = starts.get(0);
        LocalDate end = by.next(starts.get(starts.size() - 1));
        for (Resource r : session.resources()) {
            if (!r.isLabor()) {
                continue;
            }
            List<Assignment> assignments = assignments(r);
            List<Usage.Line> lines = new ArrayList<>();
            double[] work = new double[starts.size()];
            for (Assignment a : assignments) {
                double[] series = series(a, edges);
                add(work, series);
                Task t = a.getTask();
                lines.add(new Usage.Line(t.getId(), key(t), t.getName(), total(series), list(series)));
            }
            WorkCalendar cal = calendar(r, p);
            double max = r.getMaximumUnits();
            double[] available = new double[starts.size()];
            for (int i = 0; i < available.length; i++) {
                available[i] = max * cal.compare(edges[i + 1], edges[i], false) / HOUR;
            }
            List<Usage.DayLoad> days = days(assignments, cal, max, first, end);
            double top = days.stream().mapToDouble(Usage.DayLoad::peak).max().orElse(0);
            String maxUnits = Overallocations.percent(max);
            if (overallocations != null) {
                overallocations.addAll(Overallocations.merge(r.getId(), key(r), r.getName(), maxUnits, days));
            }
            resources.add(new Usage.ResourceUsage(r.getId(), key(r), r.getName(), maxUnits, total(work), list(work),
                    list(available), assignments.isEmpty() || top == 0 ? null : Overallocations.percent(top),
                    days.stream().anyMatch(Usage.DayLoad::over), List.copyOf(lines)));
        }

        List<Usage.TaskUsage> tasks = null;
        if (o.tasks()) {
            tasks = new ArrayList<>();
            List<double[]> tasksWork = new ArrayList<>();
            for (Task t : session.tasks()) {
                double[] work = new double[starts.size()];
                List<Usage.Line> lines = new ArrayList<>();
                if (t instanceof NormalTask nt && !t.isWbsParent()) {
                    List<Assignment> real = Resources.assignments(nt);
                    if (real.isEmpty()) {
                        // no resources: ProjectLibre's hidden default assignment carries the task's work, which the
                        // GUI's Task Usage shows on the task row (and the Work column counts)
                        for (Object d : nt.getAssignments()) {
                            if (((Assignment) d).isDefault()) {
                                add(work, series((Assignment) d, edges));
                            }
                        }
                    }
                    for (Assignment a : real) {
                        Resource r = a.getResource();
                        if (!r.isLabor()) {
                            continue;
                        }
                        double[] series = series(a, edges);
                        add(work, series);
                        lines.add(new Usage.Line(r.getId(), key(r), r.getName(), total(series), list(series)));
                    }
                }
                // series and totals are filled in by rollUp (summary rows from their sub-tasks)
                tasks.add(new Usage.TaskUsage(t.getId(), key(t), t.getName(), Extractor.depth(t), t.isWbsParent(), 0,
                        null, List.copyOf(lines)));
                tasksWork.add(work);
            }
            tasks = rollUp(tasks, tasksWork);
        }
        List<String> periods = starts.stream().map(LocalDate::toString).toList();
        return new Usage(by.name(), periods, List.copyOf(resources), tasks == null ? null : List.copyOf(tasks),
                overallocations == null ? null : List.copyOf(overallocations));
    }

    /** Fills in each row's series and total; a summary row gets the sum of the leaf rows below it. */
    private static List<Usage.TaskUsage> rollUp(List<Usage.TaskUsage> rows, List<double[]> tasksWork) {
        int n = rows.size();
        double[][] work = new double[n][];
        for (int i = 0; i < n; i++) {
            work[i] = tasksWork.get(i).clone();
        }
        // leaf rows add their work to every summary row above them
        List<Integer> stack = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            int level = rows.get(i).level();
            while (stack.size() > level) {
                stack.remove(stack.size() - 1);
            }
            if (!rows.get(i).summary()) {
                for (int s : stack) {
                    for (int k = 0; k < work[i].length; k++) {
                        work[s][k] += work[i][k];
                    }
                }
            }
            stack.add(i);
        }
        List<Usage.TaskUsage> result = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Usage.TaskUsage t = rows.get(i);
            result.add(new Usage.TaskUsage(t.id(), t.key(), t.name(), t.level(), t.summary(), total(work[i]),
                    list(work[i]), t.assignments()));
        }
        return result;
    }

    /** Hours of work in each period. */
    private static double[] series(Assignment a, long[] edges) {
        double[] values = new double[edges.length - 1];
        for (int i = 0; i < values.length; i++) {
            values[i] = a.work(edges[i], edges[i + 1]) / HOUR;
        }
        return values;
    }

    private static void add(double[] sum, double[] values) {
        for (int i = 0; i < sum.length; i++) {
            sum[i] += values[i];
        }
    }

    /** The resource's day-by-day load over {@code [first, end)}. */
    private static List<Usage.DayLoad> days(List<Assignment> assignments, WorkCalendar cal, double max,
                                            LocalDate first, LocalDate end) {
        List<Usage.DayLoad> days = new ArrayList<>();
        for (LocalDate d = first; d.isBefore(end); d = d.plusDays(1)) {
            long ds = Times.toMillis(d);
            long de = ds + DAY_MS;
            double working = cal.compare(de, ds, false) / HOUR;
            double available = max * working;
            double work = 0;
            List<Assignment> active = new ArrayList<>();
            for (Assignment a : assignments) {
                double w = a.work(ds, de) / HOUR;
                if (w > EPSILON_HOURS / 10) {
                    work += w;
                    active.add(a);
                }
            }
            double peak = 0;
            if (active.size() >= 2 || work > available + EPSILON_HOURS) {
                for (long hs = ds; hs < de; hs += 3_600_000L) {
                    double calHour = cal.compare(hs + 3_600_000L, hs, false) / HOUR;
                    double w = 0;
                    for (Assignment a : active) {
                        w += a.work(hs, hs + 3_600_000L) / HOUR;
                    }
                    if (calHour > 0) {
                        peak = Math.max(peak, w / calHour);
                    } else if (w > EPSILON_HOURS / 10) {
                        peak = Math.max(peak, Double.POSITIVE_INFINITY); // work outside the resource's hours
                    }
                }
                if (Double.isInfinite(peak)) {
                    peak = working > 0 ? work / working : max + 1;
                }
            } else if (active.size() == 1) {
                peak = active.get(0).getLaborUnits();
            }
            boolean over = peak > max + 1e-6 || work > available + EPSILON_HOURS;
            List<Long> ids = new ArrayList<>();
            List<String> names = new ArrayList<>();
            for (Assignment a : active) {
                ids.add(a.getTask().getId());
                names.add(a.getTask().getName());
            }
            days.add(new Usage.DayLoad(d.toString(), Overallocations.round(work), Overallocations.round(available),
                    peak, over, List.copyOf(ids), List.copyOf(names)));
        }
        return days;
    }

    /** The resource's real assignments in task row order. */
    private static List<Assignment> assignments(Resource r) {
        List<Assignment> result = new ArrayList<>();
        for (Object o : r.getAssignments()) {
            Assignment a = (Assignment) o;
            if (!a.isDefault() && a.getTask() != null) {
                result.add(a);
            }
        }
        result.sort(Comparator.comparingLong(a -> a.getTask().getId()));
        return result;
    }

    private static WorkCalendar calendar(Resource r, Project p) {
        WorkCalendar cal = r.getEffectiveWorkCalendar();
        return cal != null ? cal : p.getEffectiveWorkCalendar();
    }

    /** The day of the project finish; a finish at midnight belongs to the day before. */
    private static LocalDate lastDay(long finish) {
        java.time.LocalDateTime f = Times.fromMillis(finish);
        return f.toLocalTime().equals(java.time.LocalTime.MIDNIGHT) ? f.toLocalDate().minusDays(1) : f.toLocalDate();
    }

    private static String key(Object o) {
        String k = Fields.text(o, Extractor.KEY_FIELD);
        return k.isBlank() ? null : k;
    }

    private static double total(double[] values) {
        double sum = 0;
        for (double v : values) {
            sum += v;
        }
        return Overallocations.round(sum);
    }

    private static List<Double> list(double[] values) {
        List<Double> result = new ArrayList<>(values.length);
        for (double v : values) {
            result.add(Overallocations.round(v));
        }
        return List.copyOf(result);
    }
}
