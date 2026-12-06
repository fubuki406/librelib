package librelib.report;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.ArrayList;
import java.util.List;

/**
 * Lab lint rules on a snapshot ({@code librelib check}, docs/architecture.md §10). Pure Java: works on the records
 * {@code engine.Extractor} produces, so every rule is unit-testable without ProjectLibre.
 *
 * <p>A link on a summary task counts for its sub-tasks: ProjectLibre schedules the children of a linked phase after
 * the phase's predecessor, so they are not "dangling".
 *
 * <p>Lab 4 rules (warnings): negative total slack, and over-allocated work resources when the snapshot carries usage
 * with over-allocations (docs/decisions.md D52).
 */
public final class Checks {

    /** The labs ask for at least this many milestones (Lab 1). */
    public static final int MIN_MILESTONES = 4;

    public static final String ERROR = "error";
    public static final String WARNING = "warning";

    /**
     * One finding. {@code rule} is a stable id; {@code taskId}/{@code task} name the task, {@code resourceId}/
     * {@code resource} the resource it is about; both are absent for project-wide findings.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Finding(String severity, String rule, Long taskId, String task, Long resourceId, String resource,
                          String message) {}

    /** All findings of one file, errors first. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Report(int errors, int warnings, List<Finding> findings) {

        public static Report of(List<Finding> findings) {
            List<Finding> sorted = new ArrayList<>(findings.stream().filter(f -> ERROR.equals(f.severity())).toList());
            sorted.addAll(findings.stream().filter(f -> !ERROR.equals(f.severity())).toList());
            return new Report((int) findings.stream().filter(f -> ERROR.equals(f.severity())).count(),
                    (int) findings.stream().filter(f -> !ERROR.equals(f.severity())).count(), List.copyOf(sorted));
        }
    }

    private Checks() {}

    /** Runs every rule; needs the project and tasks sections (and usage with over-allocations for that rule). */
    public static Report run(Snapshot s) {
        List<Snapshot.TaskRow> tasks = s.tasks() == null ? List.of() : s.tasks();
        String projectStart = s.project() == null ? null : s.project().start();
        String projectFinish = s.project() == null ? null : s.project().finish();
        List<Finding> findings = new ArrayList<>();
        int[] parent = parents(tasks);

        List<Snapshot.TaskRow> milestones = tasks.stream().filter(t -> t.milestone() && !t.summary()).toList();
        if (milestones.size() < MIN_MILESTONES) {
            findings.add(new Finding(ERROR, "milestones", null, null, null, null, "the project has " + milestones.size()
                    + " milestone" + (milestones.size() == 1 ? "" : "s") + "; the labs ask for at least "
                    + MIN_MILESTONES + " (start, intermediate results, finish)"));
        }
        boolean finishMilestone = false;
        for (int i = 0; i < tasks.size(); i++) {
            Snapshot.TaskRow t = tasks.get(i);
            if (t.summary()) {
                continue;
            }
            boolean preds = linked(tasks, parent, i, true);
            boolean succs = linked(tasks, parent, i, false);
            if (t.milestone() && !zeroDuration(t.duration())) {
                findings.add(task(WARNING, "milestone-with-duration", t, "marked as a milestone but lasts "
                        + t.duration() + ": clear \"Mark task as milestone\" (or set the duration to 0)"));
            }
            if (t.level() == 0 && i > 0 && i + 1 < tasks.size() && tasks.get(i - 1).level() > 0
                    && tasks.get(i + 1).summary() && tasks.get(i + 1).level() == 0) {
                findings.add(task(WARNING, "outside-phase", t, "sits between two phases at the top level: indent it"
                        + " into the phase it belongs to"));
            }
            if (t.milestone()) {
                boolean atFinish = t.finish() != null && t.finish().equals(projectFinish);
                finishMilestone |= atFinish && preds;
                if (!preds && !succs) {
                    findings.add(task(ERROR, "milestone-unlinked", t, "milestone is not linked to any task"));
                } else if (!preds && !(t.start() != null && t.start().equals(projectStart))) {
                    findings.add(task(ERROR, "milestone-unlinked", t,
                            "milestone has no predecessor: link it to the task after which it occurs"));
                }
                continue;
            }
            if (!preds) {
                findings.add(task(WARNING, "no-predecessor", t,
                        "no predecessor: it starts at the project start; link it to the task it follows"));
            }
            if (!succs) {
                findings.add(task(WARNING, "no-successor", t,
                        "no successor: nothing depends on it; link it to the next task or a milestone"));
            }
        }
        if (!tasks.isEmpty() && projectFinish != null && !finishMilestone) {
            findings.add(new Finding(ERROR, "finish-milestone", null, null, null, null,
                    "no linked milestone at the project finish (" + projectFinish
                            + "): link the last task(s) to the final milestone"));
        }
        for (Snapshot.TaskRow t : tasks) {
            if (!t.summary() && UsageTables.isNegative(t.totalSlack())) {
                findings.add(task(WARNING, "negative-slack", t, "negative total slack (" + t.totalSlack()
                        + "): the task cannot meet its constraint or deadline; reschedule it or shorten its"
                        + " predecessors"));
            }
            if (!t.summary() && t.deadline() != null && t.finish().compareTo(t.deadline()) > 0) {
                findings.add(task(WARNING, "missed-deadline", t, "finishes " + t.finish() + ", after its deadline "
                        + t.deadline()));
            }
        }
        boolean progress = tasks.stream().anyMatch(t -> !t.summary() && t.progress() != null);
        if (progress && tasks.stream().noneMatch(t -> t.baseline() != null)) {
            findings.add(new Finding(WARNING, "progress-without-baseline", null, null, null, null,
                    "tasks have progress but no baseline is saved, so there is nothing to compare it with (Lab 5:"
                            + " save the baseline before entering progress: steps: [{baseline: save}, …])"));
        }
        if (s.usage() != null && s.usage().overallocations() != null) {
            for (Usage.Overallocation o : s.usage().overallocations()) {
                findings.add(new Finding(WARNING, "overallocated", null, null, o.resourceId(), o.resource(),
                        o.resource() + " is over-allocated "
                        + (o.from().equals(o.to()) ? "on " + o.from() : "from " + o.from() + " to " + o.to())
                        + " (" + o.days() + " working day" + (o.days() == 1 ? "" : "s") + ", peak " + o.peak()
                        + " of " + o.maxUnits() + ", " + UsageTables.number(o.work()) + " h of work for "
                        + UsageTables.number(o.available()) + " h available) on tasks " + ids(o.taskIds())
                        + ": lower the units, move a task, or give one task to another resource"));
            }
        }
        return Report.of(findings);
    }

    private static boolean zeroDuration(String duration) {
        return duration == null || duration.isBlank() || duration.strip().matches("0(\\.0+)? \\S+");
    }

    private static Finding task(String severity, String rule, Snapshot.TaskRow t, String message) {
        return new Finding(severity, rule, t.id(), t.name(), null, null, message);
    }

    /** {@code 13, 14}. */
    private static String ids(List<Long> ids) {
        return String.join(", ", ids.stream().map(String::valueOf).toList());
    }

    /** True if the task or one of its summary tasks has predecessors ({@code predecessors}) or successors. */
    private static boolean linked(List<Snapshot.TaskRow> tasks, int[] parent, int i, boolean predecessors) {
        for (int j = i; j >= 0; j = parent[j]) {
            Snapshot.TaskRow t = tasks.get(j);
            String links = predecessors ? t.predecessors() : t.successors();
            if (links != null && !links.isBlank()) {
                return true;
            }
        }
        return false;
    }

    /** Index of each row's summary task (-1 at the top level), from the outline levels. */
    static int[] parents(List<Snapshot.TaskRow> tasks) {
        int[] parent = new int[tasks.size()];
        List<Integer> stack = new ArrayList<>(); // stack.get(level) = index of the last row seen at that level
        for (int i = 0; i < tasks.size(); i++) {
            int level = tasks.get(i).level();
            while (stack.size() > level) {
                stack.remove(stack.size() - 1);
            }
            parent[i] = level == 0 || stack.size() < level ? -1 : stack.get(level - 1);
            stack.add(i);
        }
        return parent;
    }

    /** The findings as a table (severity, rule, row, task, message). */
    public static Table table(Report r) {
        List<List<String>> rows = new ArrayList<>();
        for (Finding f : r.findings()) {
            String id = f.taskId() != null ? String.valueOf(f.taskId()) : f.resourceId() != null ? "R" + f.resourceId() : "";
            String name = f.task() != null ? f.task() : f.resource() != null ? f.resource() : "";
            rows.add(List.of(f.severity(), f.rule(), id, name, f.message()));
        }
        return new Table("Check", List.of("Severity", "Rule", "ID", "Task / resource", "Message"), rows);
    }

    /** {@code 2 errors, 1 warning}. */
    public static String summary(Report r) {
        return r.errors() + " error" + (r.errors() == 1 ? "" : "s") + ", "
                + r.warnings() + " warning" + (r.warnings() == 1 ? "" : "s");
    }
}
