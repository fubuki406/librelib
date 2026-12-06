package librelib.engine;

import com.projectlibre1.pm.assignment.Assignment;
import com.projectlibre1.pm.calendar.WorkCalendar;
import com.projectlibre1.pm.calendar.WorkingCalendar;
import com.projectlibre1.pm.dependency.Dependency;
import com.projectlibre1.pm.resource.Resource;
import com.projectlibre1.pm.task.NormalTask;
import com.projectlibre1.pm.task.Project;
import com.projectlibre1.pm.task.Task;
import librelib.spec.BaseCalendarSpec;
import librelib.spec.CalendarSpec;
import librelib.spec.ChangePlan;
import librelib.spec.ChangeSet;
import librelib.spec.ChangeValidator;
import librelib.spec.FileIndex;
import librelib.spec.ProjectChange;
import librelib.spec.ResourceChange;
import librelib.spec.SpecException;
import librelib.spec.SpecProblem;
import librelib.spec.SpecValidator;
import librelib.spec.Syntax;
import librelib.spec.TaskChange;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Applies a change set to an open project (docs/architecture.md §7.2), in the order a person would use the GUI:
 * project information, calendars, resources, tasks (structure and fields, in the order listed), assignments, links.
 * The change set is validated against the file first ({@link ChangeValidator}); nothing is changed if it has errors.
 */
public final class Applier {

    /** What was changed, for the CLI's summary line. */
    public record Summary(int tasksAdded, int tasksMoved, int tasksRemoved, int tasksChanged,
                          int resourcesAdded, int resourcesRemoved, int resourcesChanged,
                          int assignmentChanges, int linkChanges, int calendarChanges, boolean projectChanged,
                          int baselinesSaved, int baselinesCleared, int projectUpdates, int progressChanges, int steps) {

        static final Summary NONE = new Summary(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, false, 0, 0, 0, 0, 0);

        /** Both summaries together (a change set and its steps). */
        Summary plus(Summary o) {
            return new Summary(tasksAdded + o.tasksAdded, tasksMoved + o.tasksMoved, tasksRemoved + o.tasksRemoved,
                    tasksChanged + o.tasksChanged, resourcesAdded + o.resourcesAdded,
                    resourcesRemoved + o.resourcesRemoved, resourcesChanged + o.resourcesChanged,
                    assignmentChanges + o.assignmentChanges, linkChanges + o.linkChanges,
                    calendarChanges + o.calendarChanges, projectChanged || o.projectChanged,
                    baselinesSaved + o.baselinesSaved, baselinesCleared + o.baselinesCleared,
                    projectUpdates + o.projectUpdates, progressChanges + o.progressChanges, steps + o.steps);
        }

        @Override
        public String toString() {
            List<String> parts = new ArrayList<>();
            add(parts, tasksAdded, "task added", "tasks added");
            add(parts, tasksMoved, "task moved", "tasks moved");
            add(parts, tasksRemoved, "task removed", "tasks removed");
            add(parts, tasksChanged, "task changed", "tasks changed");
            add(parts, resourcesAdded, "resource added", "resources added");
            add(parts, resourcesRemoved, "resource removed", "resources removed");
            add(parts, resourcesChanged, "resource changed", "resources changed");
            add(parts, assignmentChanges, "assignment change", "assignment changes");
            add(parts, linkChanges, "link change", "link changes");
            add(parts, calendarChanges, "calendar change", "calendar changes");
            if (projectChanged) {
                parts.add("project information changed");
            }
            add(parts, baselinesSaved, "baseline saved", "baselines saved");
            add(parts, baselinesCleared, "baseline cleared", "baselines cleared");
            add(parts, projectUpdates, "project update", "project updates");
            add(parts, progressChanges, "task progress entry", "task progress entries");
            add(parts, steps, "step", "steps");
            return parts.isEmpty() ? "no changes" : String.join(", ", parts);
        }

        private static void add(List<String> parts, int n, String one, String many) {
            if (n > 0) {
                parts.add(n + " " + (n == 1 ? one : many));
            }
        }
    }

    /** Warnings found while validating, and what was changed. */
    public record Result(List<SpecProblem> warnings, Summary summary) {}

    private final PodSession session;
    private final Project project;
    private final Map<ChangePlan.TaskItem, NormalTask> tasks = new IdentityHashMap<>();
    private final Map<ChangePlan.ResourceItem, Resource> resources = new IdentityHashMap<>();
    /** The file's own base calendars by name (project calendar first), then the change set's new ones. */
    private final Map<String, WorkingCalendar> calendars = new LinkedHashMap<>();
    private final Set<WorkingCalendar> touchedCalendars = new LinkedHashSet<>();
    private int calendarChanges;

    private Applier(PodSession session) {
        this.session = session;
        this.project = session.project();
    }

    /**
     * Validates the change set against the session's file and applies it, then its {@code steps} one after another,
     * each validated against the project as the steps before it left it (paths of a step's problems start with
     * {@code steps[i].}). The session is recalculated, not saved; after an error it must not be saved.
     */
    public static Result apply(PodSession session, ChangeSet changes) throws SpecException, EngineException {
        List<SpecProblem> nested = new ArrayList<>();
        for (int i = 0; i < changes.steps().size(); i++) {
            ChangeSet step = changes.steps().get(i);
            if (step == null) {
                nested.add(SpecProblem.error("steps[" + i + "]", "empty step"));
            } else if (!step.steps().isEmpty()) {
                nested.add(SpecProblem.error("steps[" + i + "].steps", "steps cannot be nested; list them in the"
                        + " top-level steps"));
            }
        }
        if (!nested.isEmpty()) {
            throw new SpecException(nested);
        }
        List<SpecProblem> warnings = new ArrayList<>();
        Summary summary = Summary.NONE;
        if (changes.hasOwnChanges() || changes.steps().isEmpty()) {
            Result own = applyOne(session, changes);
            warnings.addAll(own.warnings());
            summary = own.summary();
        }
        for (int i = 0; i < changes.steps().size(); i++) {
            String prefix = "steps[" + i + "]";
            Result r;
            try {
                r = applyOne(session, changes.steps().get(i));
            } catch (SpecException e) {
                throw new SpecException(prefixed(prefix, e.problems()));
            }
            warnings.addAll(prefixed(prefix, r.warnings()));
            summary = summary.plus(r.summary()).plus(new Summary(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, false, 0, 0, 0, 0, 1));
        }
        return new Result(warnings, summary);
    }

    private static List<SpecProblem> prefixed(String prefix, List<SpecProblem> problems) {
        return problems.stream().map(p -> new SpecProblem(p.error(), p.path().isEmpty() ? prefix
                : prefix + "." + p.path(), p.message())).toList();
    }

    private static Result applyOne(PodSession session, ChangeSet changes) throws SpecException, EngineException {
        session.activate();
        Outline.prepare(session.project());
        Applier a = new Applier(session);
        a.fileCalendars();
        ChangeValidator.Result checked = ChangeValidator.validate(changes, a.index());
        if (checked.hasErrors()) {
            throw new SpecException(checked.problems());
        }
        Summary summary = a.run(changes, checked.plan());
        session.recalculate();
        return new Result(checked.problems(), summary);
    }

    /** The file as {@link ChangeValidator} sees it. Rows are positions in outline / resource-sheet order. */
    FileIndex index() {
        List<Task> all = session.tasks();
        List<Resource> res = session.resources();
        Map<Task, Integer> taskRows = new IdentityHashMap<>();
        for (int i = 0; i < all.size(); i++) {
            taskRows.put(all.get(i), i + 1);
        }
        Map<Resource, Integer> resourceRows = new IdentityHashMap<>();
        for (int i = 0; i < res.size(); i++) {
            resourceRows.put(res.get(i), i + 1);
        }
        List<FileIndex.TaskInfo> taskInfos = new ArrayList<>();
        for (Task t : all) {
            Task parent = t.getWbsParentTask();
            List<Integer> assigned = new ArrayList<>();
            if (t instanceof NormalTask nt) {
                for (Assignment a : Resources.assignments(nt)) {
                    Integer row = resourceRows.get(a.getResource());
                    if (row != null) {
                        assigned.add(row);
                    }
                }
            }
            List<Integer> predecessors = new ArrayList<>();
            for (Object o : t.getPredecessorList()) {
                if (o instanceof Dependency d && d.getPredecessor() instanceof Task p && taskRows.containsKey(p)) {
                    predecessors.add(taskRows.get(p));
                }
            }
            taskInfos.add(new FileIndex.TaskInfo(taskRows.get(t), key(t), t.getName(),
                    parent == null ? 0 : taskRows.getOrDefault(parent, 0), assigned, predecessors,
                    !t.isWbsParent() && t.isZeroDuration(), Fields.number(t, "percentComplete")));
        }
        List<FileIndex.ResourceInfo> resourceInfos = new ArrayList<>();
        for (Resource r : res) {
            String calendar = r.getBaseCalendar() instanceof WorkingCalendar c ? c.getName() : null;
            resourceInfos.add(new FileIndex.ResourceInfo(resourceRows.get(r), key(r), r.getName(), !r.isLabor(),
                    calendar));
        }
        return new FileIndex(taskInfos, resourceInfos, List.copyOf(calendars.keySet()), projectCalendar().getName());
    }

    private static String key(Object o) {
        String k = Fields.text(o, Extractor.KEY_FIELD);
        return k.isBlank() ? null : k;
    }

    private WorkingCalendar projectCalendar() {
        return (WorkingCalendar) project.getWorkCalendar();
    }

    /**
     * The file's own base calendars by name: the project calendar and those its tasks and resources are based on. A
     * built-in instance shared by the JVM (resources re-linked by name, D40) is not the file's and is left out.
     */
    private void fileCalendars() {
        addFileCalendar(projectCalendar());
        for (Resource r : session.resources()) {
            addFileCalendar(r.getBaseCalendar());
        }
    }

    /**
     * One instance per calendar name, as the saved file will have it: when ProjectLibre opens a file it links resource
     * calendars by name (D40), so a resource on another instance of "П'ятиденка" than the project's would follow the
     * project's after the next open, but not in this session; edits to the calendar would then reach the file only
     * after a re-open, and the summary printed now would differ from the file (D48).
     */
    private void linkCalendarsByName() throws EngineException {
        for (Resource r : session.resources()) {
            if (r.getBaseCalendar() instanceof WorkingCalendar wc && wc.getName() != null) {
                WorkingCalendar canonical = calendars.get(wc.getName());
                if (canonical != null && canonical != wc) {
                    Resources.setBaseCalendar(r, canonical);
                }
            }
        }
    }

    private void addFileCalendar(WorkCalendar c) {
        if (!(c instanceof WorkingCalendar wc)) {
            return;
        }
        WorkingCalendar base = wc.isBaseCalendar() ? wc : wc.getBaseCalendar() instanceof WorkingCalendar b ? b : null;
        if (base == null || base.getName() == null || base == Calendars.builtin(base.getName())) {
            return;
        }
        calendars.putIfAbsent(base.getName(), base);
    }

    // ---------------------------------------------------------------- applying

    private Summary run(ChangeSet changes, ChangePlan plan) throws SpecException, EngineException {
        List<Task> fileTasks = session.tasks();
        for (ChangePlan.TaskItem item : plan.fileTasks()) {
            tasks.put(item, (NormalTask) fileTasks.get(item.row - 1));
        }
        List<Resource> fileResources = session.resources();
        for (ChangePlan.ResourceItem item : plan.fileResources()) {
            resources.put(item, fileResources.get(item.row - 1));
        }
        boolean projectChanged = projectInfo(changes.project());
        linkCalendarsByName();
        calendars(changes);
        int[] res = resources(plan);
        int[] tsk = tasks(plan);
        int assignmentChanges = assignments(plan);
        int linkChanges = links(plan);
        int[] tracking = tracking(plan);
        return new Summary(tsk[0], tsk[1], tsk[2], tsk[3], res[0], res[1], res[2], assignmentChanges, linkChanges,
                calendarChanges, projectChanged, tracking[0], tracking[1], tracking[2], tracking[3], 0);
    }

    /**
     * M7: on the scheduled plan, the baseline, then Update Project, then the progress of single tasks in the order
     * listed. @return baselines saved, cleared, project updates, progress entries
     */
    private int[] tracking(ChangePlan plan) throws SpecException {
        int[] n = new int[4];
        if (plan.baseline() == null && plan.updateProject() == null && plan.progressOps().isEmpty()) {
            return n;
        }
        session.recalculate();
        ChangePlan.BaselineOp b = plan.baseline();
        if (b != null) {
            Tracking.baseline(project, b.save(), selected(b.tasks()));
            n[b.save() ? 0 : 1]++;
            session.recalculate();
        }
        ChangePlan.UpdateProjectOp u = plan.updateProject();
        if (u != null) {
            Tracking.updateProject(project, session.tasks(), u.date(), u.reschedule(), u.prorated(), selected(u.tasks()));
            n[2]++;
            session.recalculate();
        }
        for (ChangePlan.ProgressOp op : plan.progressOps()) {
            Tracking.progress(tasks.get(op.task()), op.change(), op.path());
            n[3]++;
        }
        return n;
    }

    private List<Task> selected(List<ChangePlan.TaskItem> items) {
        return items == null ? null : items.stream().map(i -> (Task) tasks.get(i)).toList();
    }

    private boolean projectInfo(ProjectChange p) throws SpecException, EngineException {
        if (p == null) {
            return false;
        }
        if (p.name() != null) {
            project.setName(p.name().strip());
        }
        Edits.set(project, "manager", p.manager(), "project.manager");
        Edits.set(project, "notes", p.notes(), "project.notes");
        if (p.start() != null) {
            session.setStart(Times.toMillis(Edits.parse("project.start",
                    () -> Syntax.dateTime(p.start(), Syntax.DEFAULT_START))));
        }
        return p.name() != null || p.manager() != null || p.notes() != null || p.start() != null;
    }

    private void calendars(ChangeSet changes) throws SpecException {
        CalendarSpec c = changes.calendar();
        Builder.calendarOptions(project, c);
        if (c != null && (c.hoursPerDay() != null || c.hoursPerWeek() != null || c.daysPerMonth() != null)) {
            calendarChanges++;
        }
        for (int i = 0; i < changes.calendars().size(); i++) {
            BaseCalendarSpec spec = changes.calendars().get(i);
            String path = "calendars[" + i + "]";
            String name = spec.name().strip();
            WorkingCalendar cal = calendars.get(name);
            if (cal == null) {
                // a new calendar: a copy of the file's calendar of that name, or of a built-in one
                String from = spec.copyOf() == null ? SpecValidator.STANDARD : spec.copyOf().strip();
                WorkingCalendar source = calendars.containsKey(from) ? calendars.get(from) : Calendars.builtin(from);
                cal = Calendars.copy(source, name);
                Calendars.register(cal);
                calendars.put(name, cal);
            }
            Edits.editCalendar(cal, spec.week(), spec.exceptions(), path);
            touchedCalendars.add(cal);
            calendarChanges++;
        }
        if (c != null) {
            WorkingCalendar cal = projectCalendar();
            if (c.name() != null && !c.name().strip().equals(cal.getName())) {
                cal = calendarFor(c.name().strip());
                project.setWorkCalendar(cal);
                touchedCalendars.add(cal);
                calendarChanges++;
            }
            if (!c.week().isEmpty() || !c.exceptions().isEmpty()) {
                Edits.editCalendar(cal, c.week(), c.exceptions(), "calendar");
                touchedCalendars.add(cal);
                calendarChanges++;
            }
        }
        for (WorkingCalendar cal : touchedCalendars) {
            Calendars.saveAndUpdate(cal);
        }
        if (!touchedCalendars.isEmpty()) {
            Calendars.invalidateResources(session.resources(), session.tasks(), touchedCalendars);
        }
    }

    /** A calendar by name: the file's or a new one, else a project-private copy of a built-in one (D25, D40). */
    private WorkingCalendar calendarFor(String name) {
        return calendars.computeIfAbsent(name, n -> Calendars.copy(Calendars.builtin(n), n));
    }

    /** @return added, removed, changed */
    private int[] resources(ChangePlan plan) throws SpecException, EngineException {
        int[] n = new int[3];
        for (ChangePlan.ResourceOp op : plan.resourceOps()) {
            switch (op) {
                case ChangePlan.RemoveResource r -> {
                    Resources.remove(project, resources.get(r.resource()));
                    n[1]++;
                }
                case ChangePlan.CreateResource cr -> {
                    ResourceChange c = cr.change();
                    Resource res = Resources.add(project, c.name().strip());
                    Outline.renumberResources(project);
                    resources.put(cr.resource(), res);
                    boolean material = cr.resource().material();
                    Edits.resourceFields(res, c.toSpec(), material, cr.path());
                    // new resources follow the project calendar unless they name one (D40)
                    String calendar = c.calendar() != null ? c.calendar().strip()
                            : projectCalendar().getName();
                    setCalendar(res, calendar, cr.path());
                    n[0]++;
                }
                case ChangePlan.UpdateResource u -> {
                    ResourceChange c = u.change();
                    Resource res = resources.get(u.resource());
                    Edits.set(res, "name", c.name() == null ? null : c.name().strip(), u.path() + ".name");
                    Edits.resourceFields(res, c.toSpec(), u.resource().material(), u.path());
                    if (c.calendar() != null) {
                        setCalendar(res, c.calendar().strip(), u.path());
                    }
                    n[2]++;
                }
            }
        }
        return n;
    }

    private void setCalendar(Resource res, String name, String path) throws SpecException {
        WorkingCalendar cal = name.equals(projectCalendar().getName()) ? projectCalendar() : calendarFor(name);
        try {
            Resources.setBaseCalendar(res, cal);
        } catch (EngineException e) {
            throw new SpecException(path + ".calendar", e.getMessage());
        }
    }

    /** @return added, moved, removed, changed */
    private int[] tasks(ChangePlan plan) throws SpecException, EngineException {
        int[] n = new int[4];
        for (ChangePlan.TaskOp op : plan.taskOps()) {
            switch (op) {
                case ChangePlan.RemoveTask r -> {
                    Outline.remove(project, tasks.get(r.task()));
                    n[2]++;
                }
                case ChangePlan.CreateTask c -> {
                    NormalTask task = session.addTask(c.change().name().strip(), null);
                    tasks.put(c.task(), task);
                    place(task, c.parent(), c.before(), c.path());
                    Edits.taskFields(task, c.change().toSpec(), false, c.path());
                    Edits.taskResourceFields(task, c.change().toSpec(), c.path());
                    n[0]++;
                }
                case ChangePlan.MoveTask m -> {
                    place(tasks.get(m.task()), m.parent(), m.before(), m.path());
                    n[1]++;
                }
                case ChangePlan.UpdateTask u -> {
                    TaskChange c = u.change();
                    NormalTask task = tasks.get(u.task());
                    Edits.set(task, "name", c.name() == null ? null : c.name().strip(), u.path() + ".name");
                    boolean summary = task.isWbsParent();
                    Edits.taskFields(task, c.toSpec(), summary, u.path());
                    if (!summary) {
                        Edits.taskResourceFields(task, c.toSpec(), u.path());
                    }
                    if (hasOwnFields(c)) {
                        n[3]++;
                    }
                }
            }
        }
        return n;
    }

    private static boolean hasOwnFields(TaskChange c) {
        return c.key() != null || c.name() != null || c.duration() != null || c.estimated() != null
                || c.milestone() != null || c.wbs() != null || c.notes() != null || c.type() != null
                || c.effortDriven() != null || c.fixedCost() != null || c.fixedCostAccrual() != null
                || c.replacesLinks() || !c.addPredecessors().isEmpty() || !c.removePredecessors().isEmpty()
                || c.assign() != null || !c.addAssign().isEmpty() || !c.removeAssign().isEmpty()
                || c.constraint() != null || c.deadline() != null;
    }

    private void place(NormalTask task, ChangePlan.TaskItem parent, ChangePlan.TaskItem before, String path)
            throws SpecException {
        try {
            Outline.move(project, task, parent == null ? null : tasks.get(parent),
                    before == null ? null : tasks.get(before));
        } catch (EngineException e) {
            throw new SpecException(path, e.getMessage());
        }
    }

    private int assignments(ChangePlan plan) throws SpecException, EngineException {
        int n = 0;
        for (ChangePlan.AssignOp op : plan.assignOps()) {
            NormalTask task = tasks.get(op.task());
            Map<Resource, Assignment> current = new HashMap<>();
            for (Assignment a : Resources.assignments(task)) {
                current.put(a.getResource(), a);
            }
            List<Resources.Unit> add = new ArrayList<>();
            switch (op.mode()) {
                case REPLACE -> {
                    Set<Resource> wanted = new LinkedHashSet<>();
                    for (ChangePlan.Units u : op.units()) {
                        wanted.add(resources.get(u.resource()));
                    }
                    for (Map.Entry<Resource, Assignment> e : current.entrySet()) {
                        if (!wanted.contains(e.getKey())) {
                            Resources.unassign(e.getValue());
                            n++;
                        }
                    }
                    for (ChangePlan.Units u : op.units()) {
                        Resource r = resources.get(u.resource());
                        Assignment a = current.get(r);
                        if (a == null) {
                            add.add(new Resources.Unit(r, u.units()));
                        } else if (Math.abs(a.getUnits() - u.units()) > 1e-9) {
                            try {
                                Resources.setUnits(a, u.units());
                            } catch (EngineException e) {
                                throw new SpecException(u.path(), "ProjectLibre rejected the units: " + e.getMessage());
                            }
                            n++;
                        }
                    }
                }
                case ADD -> {
                    for (ChangePlan.Units u : op.units()) {
                        add.add(new Resources.Unit(resources.get(u.resource()), u.units()));
                    }
                }
                case REMOVE -> {
                    for (ChangePlan.ResourceItem r : op.remove()) {
                        Resources.unassign(current.get(resources.get(r)));
                        n++;
                    }
                }
            }
            try {
                Resources.assign(task, add);
            } catch (EngineException e) {
                throw new SpecException(op.path(), e.getMessage());
            }
            n += add.size();
        }
        return n;
    }

    private int links(ChangePlan plan) throws SpecException {
        int n = 0;
        for (ChangePlan.LinkOp op : plan.linkOps()) {
            NormalTask task = tasks.get(op.task());
            List<String> parts = new ArrayList<>();
            if (op.mode() != ChangePlan.Mode.REPLACE) {
                // the existing links, in ProjectLibre's own text (row ids are current: the outline is final)
                Set<Long> gone = new LinkedHashSet<>();
                for (ChangePlan.TaskItem r : op.remove()) {
                    gone.add(tasks.get(r).getId());
                }
                for (String part : Fields.text(task, "predecessors").split(";")) {
                    String p = part.strip();
                    if (p.isEmpty()) {
                        continue;
                    }
                    long id = Long.parseLong(p.replaceAll("^(\\d+).*$", "$1"));
                    if (!gone.contains(id)) {
                        parts.add(p);
                    }
                }
            }
            for (ChangePlan.Link l : op.links()) {
                parts.add(l.link().toProjectLibre(tasks.get(l.predecessor()).getId()));
            }
            // where ProjectLibre's own objections (a circular link) are reported: the list the links came from
            String path = op.links().isEmpty() ? op.path() + (op.mode() == ChangePlan.Mode.REMOVE
                    ? ".remove_predecessors" : ".predecessors")
                    : op.links().get(0).path().replaceAll("\\[\\d+]$", "");
            Edits.set(task, "predecessors", String.join(";", parts), path);
            n += Math.max(1, op.links().size() + op.remove().size());
        }
        return n;
    }
}
