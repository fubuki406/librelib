package librelib.report;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * Timephased work: ProjectLibre's Resource Usage and Task Usage views, and the over-allocations found in them
 * (docs/architecture.md §8, docs/decisions.md D51). Built by {@code engine.UsageReader}.
 *
 * <p>Every series has one value per period of {@link #periods()}, in hours. Only work resources
 * are listed: ProjectLibre keeps no timephased quantity for material assignments (their work exists only as a
 * total). {@code available} is what the resource can work in a period: its max units times the working time of its
 * calendar, as ProjectLibre's histogram computes it.
 *
 * @param by              {@code day}, {@code week} (weeks start on Monday) or {@code month}
 * @param periods         the first day of each period, {@code yyyy-MM-dd}
 * @param resources       Resource Usage: every work resource with its assignments
 * @param tasks           Task Usage: every task with its assignments (null unless asked for); a task without
 *                        resources still has its work (ProjectLibre's hidden default assignment), as in the GUI
 * @param overallocations periods in which a work resource has more work than it can do (null unless asked for)
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Usage(
        String by,
        List<String> periods,
        List<ResourceUsage> resources,
        List<TaskUsage> tasks,
        List<Overallocation> overallocations) {

    /**
     * The periods {@code [from, to)} only (pages of a usage diagram). Totals, peaks and over-allocations stay those of
     * the whole range.
     */
    public Usage window(int from, int to) {
        List<ResourceUsage> rs = resources.stream().map(r -> new ResourceUsage(r.id(), r.key(), r.name(), r.maxUnits(),
                r.total(), r.work().subList(from, to), r.available().subList(from, to), r.peak(), r.overallocated(),
                lines(r.assignments(), from, to))).toList();
        List<TaskUsage> ts = tasks == null ? null : tasks.stream().map(t -> new TaskUsage(t.id(), t.key(), t.name(),
                t.level(), t.summary(), t.total(), t.work().subList(from, to), lines(t.assignments(), from, to)))
                .toList();
        return new Usage(by, periods.subList(from, to), rs, ts, overallocations);
    }

    private static List<Line> lines(List<Line> lines, int from, int to) {
        return lines.stream().map(l -> new Line(l.id(), l.key(), l.name(), l.total(), l.work().subList(from, to)))
                .toList();
    }

    /**
     * One work resource. {@code peak} is the highest load at any time in the range ({@code 200%}), comparable with
     * {@code maxUnits}; absent when it has no assignments.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ResourceUsage(
            long id,
            String key,
            String name,
            String maxUnits,
            double total,
            List<Double> work,
            List<Double> available,
            String peak,
            boolean overallocated,
            List<Line> assignments) {}

    /** One task (summary tasks too: the sum of their sub-tasks). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TaskUsage(
            long id,
            String key,
            String name,
            int level,
            boolean summary,
            double total,
            List<Double> work,
            List<Line> assignments) {}

    /**
     * An assignment row: under a resource it names the task, under a task the resource.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Line(
            long id,
            String key,
            String name,
            double total,
            List<Double> work) {}

    /**
     * Consecutive working days on which a work resource is over-allocated: at some time of each day its assignments
     * add up to more than its max units. {@code from}/{@code to} are days ({@code yyyy-MM-dd}); {@code days} counts the
     * over-allocated days; {@code work} and {@code available} are the hours on those days; {@code peak} is the highest
     * load ({@code 200%}); {@code tasks} are the rows of the tasks it works on then.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Overallocation(
            long resourceId,
            String resourceKey,
            String resource,
            String from,
            String to,
            int days,
            String peak,
            String maxUnits,
            double work,
            double available,
            List<Long> taskIds,
            List<String> tasks) {}

    /**
     * One day of a work resource, the input of {@link Overallocations#merge}: hours of work and available hours,
     * the highest load that day as a fraction ({@code 2.0} = 200%), whether it is over-allocated, and the tasks worked
     * on that day.
     */
    public record DayLoad(String date, double work, double available, double peak, boolean over, List<Long> taskIds,
                          List<String> tasks) {}
}
