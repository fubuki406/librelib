package librelib.engine;

import com.projectlibre1.options.CalendarOption;
import com.projectlibre1.pm.scheduling.ScheduleService;
import com.projectlibre1.pm.task.NormalTask;
import com.projectlibre1.pm.task.Project;
import com.projectlibre1.pm.task.Task;
import com.projectlibre1.util.DateTime;
import librelib.spec.ConstraintSpec;
import librelib.spec.SpecException;
import librelib.spec.Syntax;
import librelib.spec.TaskChange;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Lab 5 (M7, docs/architecture.md §7.4): constraints and deadlines, Save/Clear Baseline, Update Project, and the
 * progress of single tasks, each the way the GUI does it: fields where the GUI types into a field (D5), otherwise the
 * call the GUI's dialog or tool makes.
 */
final class Tracking {

    /** The baseline librelib saves and shows: ProjectLibre's "Baseline" (snapshot 0). */
    static final Integer BASELINE = 0;

    private Tracking() {}

    // ---------------------------------------------------------------- plan fields

    /** Constraint type and date, as in Task Information &gt; Advanced (the type first, then its date). */
    static void constraint(NormalTask task, ConstraintSpec c, String path) throws SpecException {
        if (c == null) {
            return;
        }
        int type = Edits.parse(path + ".type", () -> Syntax.constraintType(c.type()));
        Edits.set(task, "constraintType", Syntax.CONSTRAINT_NAMES.get(type), path + ".type");
        if (Syntax.constraintNeedsDate(type)) {
            LocalDateTime date = Edits.parse(path + ".date", () -> Syntax.constraintDate(c.date(), type));
            setDate(task, "constraintDate", Times.toMillis(date), path + ".date");
        }
    }

    /** A deadline: the day given; ProjectLibre keeps it at the end of that working day. */
    static void deadline(NormalTask task, String text, String path) throws SpecException {
        if (text == null) {
            return;
        }
        LocalDate day = Edits.parse(path, () -> Syntax.dateTime(text, LocalTime.MIDNIGHT)).toLocalDate();
        setDate(task, "deadline", Times.toMillis(day.atStartOfDay()), path);
    }

    /** The constraint in spec form; null for ASAP (the default) and for summary tasks. */
    static ConstraintSpec constraintOf(Task t) {
        int type = Syntax.CONSTRAINT_NAMES.indexOf(Fields.text(t, "constraintType").strip());
        if (type <= 0 || t.isWbsParent()) {
            return null;
        }
        Long date = Syntax.constraintNeedsDate(type) ? Fields.date(t, "constraintDate") : null;
        return new ConstraintSpec(Syntax.CONSTRAINT_TYPES.get(type),
                date == null ? null : Times.fromMillis(date).toString());
    }

    /**
     * The status date Update Project set, or null: unset, ProjectLibre's getter answers the end of today, which is
     * not part of the file.
     */
    static Long statusDate(Project project) {
        try {
            java.lang.reflect.Field f = Project.class.getDeclaredField("statusDate");
            f.setAccessible(true);
            long raw = f.getLong(project);
            return raw == 0 ? null : raw;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    // ---------------------------------------------------------------- baseline and Update Project

    /**
     * Save Baseline / Clear Baseline (File &gt; Save Baseline): for every task, or for the given tasks and their
     * sub-tasks.
     */
    static void baseline(Project project, boolean save, List<Task> selected) {
        boolean all = selected == null;
        List<Task> tasks = all ? null : withSubTasks(selected);
        if (save) {
            project.saveCurrentToSnapshot(BASELINE, all, tasks, false);
        } else {
            project.clearSnapshot(BASELINE, all, tasks, false);
        }
    }

    /**
     * Tools &gt; Update Project, as its command runs it ({@code UpdateProjectCommand}): the status date and then every
     * task (entire project) or the leaf tasks of the selected ones. The date counts as a whole day: the command uses
     * midnight after it. ProjectLibre itself does nothing for a selected summary row, so librelib updates its sub-tasks.
     */
    static void updateProject(Project project, List<Task> all, LocalDate date, boolean reschedule, boolean prorated,
                              List<Task> selected) {
        long through = DateTime.nextDay(Times.toMillis(date.atStartOfDay()));
        project.setStatusDate(through);
        List<Task> tasks = selected == null ? all
                : withSubTasks(selected).stream().filter(t -> !t.isWbsParent()).toList();
        for (Task t : tasks) {
            t.updateProjectTask(through, !reschedule, prorated);
        }
    }

    /** The tasks and all their sub-tasks, in outline order, each once. */
    private static List<Task> withSubTasks(List<Task> tasks) {
        Set<Task> result = new LinkedHashSet<>();
        for (Task t : tasks) {
            add(result, t);
        }
        return new ArrayList<>(result);
    }

    private static void add(Set<Task> result, Task t) {
        result.add(t);
        for (Object child : t.getWbsChildrenNodes() == null ? List.of() : t.getWbsChildrenNodes()) {
            Object impl = child instanceof com.projectlibre1.grouping.core.Node n ? n.getImpl() : child;
            if (impl instanceof Task c) {
                add(result, c);
            }
        }
    }

    // ---------------------------------------------------------------- progress of one task

    /**
     * What the Update Tasks dialog enters, in its order: actual start, % complete, actual finish; then a pause, made
     * like the GUI's split tool (the remaining work moves later; work and cost stay).
     */
    static void progress(NormalTask task, TaskChange c, String path) throws SpecException {
        if (c.actualStart() != null) {
            LocalDateTime start = Edits.parse(path + ".actual_start",
                    () -> Syntax.dateTime(c.actualStart(), Syntax.DEFAULT_START));
            setDate(task, "actualStart", Times.toMillis(start), path + ".actual_start");
        }
        if (c.percentComplete() != null) {
            double pc = Edits.parse(path + ".percent_complete", () -> Syntax.percentComplete(c.percentComplete()));
            Edits.set(task, "percentComplete", Syntax.number(pc * 100) + "%", path + ".percent_complete");
        }
        if (c.actualFinish() != null) {
            LocalDateTime finish = Edits.parse(path + ".actual_finish",
                    () -> Syntax.dateTime(c.actualFinish(), Syntax.DEFAULT_FINISH));
            setDate(task, "actualFinish", Times.toMillis(finish), path + ".actual_finish");
        }
        if (c.pause() != null || c.resume() != null) {
            pause(task, c, path);
        }
    }

    /** Splits the task where its work stopped, up to {@code resume} or for {@code pause}. */
    private static void pause(NormalTask task, TaskChange c, String path) throws SpecException {
        String field = path + (c.pause() != null ? ".pause" : ".resume");
        long stop = task.getStop();
        double pc = Fields.number(task, "percentComplete");
        if (stop == 0 || pc <= 0 || pc >= 1) {
            throw new SpecException(field, "the task is not in progress (" + Fields.text(task, "percentComplete")
                    + " complete); a pause splits the remaining work of a task in progress");
        }
        long to;
        if (c.resume() != null) {
            to = Times.toMillis(Edits.parse(field, () -> Syntax.dateTime(c.resume(), Syntax.DEFAULT_START)));
        } else {
            Syntax.Duration d = Edits.parse(field, () -> Syntax.duration(c.pause()));
            to = task.getEffectiveWorkCalendar().add(stop, millis(d), false);
        }
        long from = task.getEffectiveWorkCalendar().adjustInsideCalendar(stop, false);
        if (task.getEffectiveWorkCalendar().compare(to, from, false) <= 0) {
            throw new SpecException(field, "the work stopped at " + Times.format(stop) + "; the remaining work can only"
                    + " resume after that (got " + Times.format(to) + ")");
        }
        ScheduleService.getInstance().split(null, task, from, to, null);
    }

    /** A duration in ProjectLibre's working-time millis, by the file's calendar options (1d = hours per day). */
    static long millis(Syntax.Duration d) {
        CalendarOption o = CalendarOption.getInstance();
        double hour = 3_600_000d;
        double unit = switch (d.unit()) {
            case MINUTES -> 60_000d;
            case HOURS -> hour;
            case DAYS -> o.getHoursPerDay() * hour;
            case WEEKS -> o.getHoursPerWeek() * hour;
            case MONTHS -> o.getDaysPerMonth() * o.getHoursPerDay() * hour;
        };
        return Math.round(d.amount() * unit);
    }

    private static void setDate(Task task, String field, long millis, String path) throws SpecException {
        try {
            Fields.field(field).setValue(task, null, new Date(millis));
        } catch (RuntimeException e) {
            throw new SpecException(path, "ProjectLibre rejected the value: " + e.getMessage());
        }
    }
}
