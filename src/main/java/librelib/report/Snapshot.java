package librelib.report;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * What ProjectLibre computed for a file, as plain records (docs/architecture.md §8). Built by
 * {@code engine.Extractor}, printed by {@code show}. Sections not requested are null (omitted in JSON).
 * Dates are wall-clock {@code yyyy-MM-dd HH:mm}; durations and work are ProjectLibre's own text
 * ({@code 4.75 days}, {@code 35 hours}); costs are numbers.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Snapshot(
        ProjectInfo project,
        Statistics statistics,
        List<TaskRow> tasks,
        List<ResourceRow> resources,
        List<AssignmentRow> assignments,
        List<CalendarInfo> calendars,
        Usage usage) {

    /** The same snapshot with the usage section ({@code show --usage}). */
    public Snapshot withUsage(Usage u) {
        return new Snapshot(project, statistics, tasks, resources, assignments, calendars, u);
    }

    /** Project information and calendar options; {@code statusDate} once Update Project set one (M7). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ProjectInfo(
            String name,
            String manager,
            String notes,
            String start,
            String finish,
            String calendar,
            double hoursPerDay,
            double hoursPerWeek,
            double daysPerMonth,
            int taskCount,
            int resourceCount,
            String statusDate) {

        /** Without a status date. */
        public ProjectInfo(String name, String manager, String notes, String start, String finish, String calendar,
                           double hoursPerDay, double hoursPerWeek, double daysPerMonth, int taskCount,
                           int resourceCount) {
            this(name, manager, notes, start, finish, calendar, hoursPerDay, hoursPerWeek, daysPerMonth, taskCount,
                    resourceCount, null);
        }
    }

    /** Project &gt; Statistics: current, baseline, actual and remaining values. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Statistics(
            String start,
            String finish,
            String baselineStart,
            String baselineFinish,
            String actualStart,
            String actualFinish,
            String duration,
            String baselineDuration,
            String actualDuration,
            String remainingDuration,
            String work,
            String baselineWork,
            String actualWork,
            String remainingWork,
            double cost,
            double baselineCost,
            double actualCost,
            double remainingCost) {}

    /**
     * One task row. {@code id} is the GUI's row number; {@code outline} is the outline number (1, 1.2, …);
     * {@code wbs} is ProjectLibre's free-text WBS column; {@code key} is the spec key (Text30).
     * {@code predecessors} and {@code successors} are ProjectLibre's link text with row ids ({@code 9SS+2 days;11}).
     * {@code type} is the task type in spec form ({@code fixed_units}); {@code work} is ProjectLibre's text
     * ({@code 32 hours}); {@code cost} includes resources and the fixed cost; {@code resourceNames} is the GUI's
     * Resource Names column ({@code Менеджер проєкту;Бізнес-аналітик[50%]}).
     * {@code critical}, {@code totalSlack} and {@code freeSlack} are ProjectLibre's critical path values (slack as its
     * duration text, negative when the task is late for a constraint: {@code -2 days}); the early and late dates are
     * the window the slack comes from. M7: {@code constraint} in spec form ({@code must_start_on}; absent for as soon
     * as possible) with its {@code constraintDate}; {@code deadline}; {@code progress} and {@code baseline} (absent
     * while the task has none).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TaskRow(
            long id,
            String key,
            String outline,
            String wbs,
            int level,
            String name,
            boolean summary,
            boolean milestone,
            boolean estimated,
            String duration,
            String start,
            String finish,
            String predecessors,
            String successors,
            String notes,
            String type,
            boolean effortDriven,
            String work,
            double cost,
            Double fixedCost,
            String fixedCostAccrual,
            String resourceNames,
            boolean critical,
            String totalSlack,
            String freeSlack,
            String earlyStart,
            String earlyFinish,
            String lateStart,
            String lateFinish,
            String constraint,
            String constraintDate,
            String deadline,
            Progress progress,
            Baseline baseline) {

        /** A row without the M7 fields (no constraint, deadline, progress or baseline). */
        public TaskRow(long id, String key, String outline, String wbs, int level, String name, boolean summary,
                       boolean milestone, boolean estimated, String duration, String start, String finish,
                       String predecessors, String successors, String notes, String type, boolean effortDriven,
                       String work, double cost, Double fixedCost, String fixedCostAccrual, String resourceNames,
                       boolean critical, String totalSlack, String freeSlack, String earlyStart, String earlyFinish,
                       String lateStart, String lateFinish) {
            this(id, key, outline, wbs, level, name, summary, milestone, estimated, duration, start, finish,
                    predecessors, successors, notes, type, effortDriven, work, cost, fixedCost, fixedCostAccrual,
                    resourceNames, critical, totalSlack, freeSlack, earlyStart, earlyFinish, lateStart, lateFinish,
                    null, null, null, null, null);
        }

        /** % complete as a number (0 … 100); 0 without progress. */
        public double percent() {
            return progress == null ? 0 : progress.percent();
        }
    }

    /**
     * The progress of a task (M7), present once it has any: {@code percentComplete} as ProjectLibre shows it
     * ({@code 50%}); the actual dates once entered; {@code stop} and {@code resume} (where the done work ends and the
     * remaining work goes on) while it is in progress; actual and remaining duration, work and cost. A summary task
     * shows the sums of its sub-tasks' costs (ProjectLibre computes those for the GUI's table only).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Progress(
            String percentComplete,
            String actualStart,
            String actualFinish,
            String stop,
            String resume,
            String actualDuration,
            String remainingDuration,
            String actualWork,
            String remainingWork,
            double actualCost,
            double remainingCost) {

        /** 50.0 for {@code 50%}. */
        public double percent() {
            String s = percentComplete == null ? "" : percentComplete.replaceAll("[^0-9.]", "");
            return s.isEmpty() ? 0 : Double.parseDouble(s);
        }
    }

    /**
     * A task's baseline (M7), present once a baseline is saved for it: its dates, duration, work and cost then, and the
     * variances (current − baseline; ProjectLibre's Start and Finish Variance columns). A summary task's costs are the
     * sums of its sub-tasks'.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Baseline(
            String start,
            String finish,
            String duration,
            String work,
            double cost,
            String startVariance,
            String finishVariance,
            double costVariance) {}

    /**
     * A row of the resource sheet. Enumerations are in spec form ({@code work}, {@code prorated}); rates as in the spec
     * ({@code 550/h}; material: a price per unit); {@code maxUnits} as a percentage (work resources only);
     * {@code calendar} is the base calendar; {@code work} and {@code cost} are the totals over all assignments.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ResourceRow(
            long id,
            String key,
            String name,
            String type,
            String initials,
            String group,
            String email,
            String materialLabel,
            String maxUnits,
            String standardRate,
            String overtimeRate,
            double costPerUse,
            String accrueAt,
            String calendar,
            String work,
            double cost,
            String notes) {}

    /**
     * An assignment (Task Usage / Resource Usage rows). {@code units}: a percentage for work resources
     * ({@code 50%}), a quantity for material ones ({@code 2}, or {@code 2 компл.} with a material label).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AssignmentRow(
            long taskId,
            String taskKey,
            String task,
            long resourceId,
            String resourceKey,
            String resource,
            String units,
            String work,
            double cost,
            String start,
            String finish) {}

    /**
     * A base calendar used by the project, a task or a resource. {@code week} maps mon … sun to working ranges
     * ({@code []} = non-working).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CalendarInfo(
            String name,
            List<String> usedBy,
            java.util.Map<String, List<String>> week,
            List<CalendarException> exceptions) {}

    /**
     * A dated exception. {@code artifact} marks an exception that does not start at midnight: ProjectLibre's
     * time-zone-shifted XML import leaves those behind (docs/research/feasibility.md §4).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CalendarException(
            String date,
            String to,
            boolean working,
            List<String> hours,
            Boolean artifact) {}
}
