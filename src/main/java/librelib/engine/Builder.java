package librelib.engine;

import com.projectlibre1.options.CalendarOption;
import com.projectlibre1.pm.calendar.WorkingCalendar;
import com.projectlibre1.pm.resource.Resource;
import com.projectlibre1.pm.task.NormalTask;
import com.projectlibre1.pm.task.Project;
import librelib.spec.BaseCalendarSpec;
import librelib.spec.CalendarSpec;
import librelib.spec.ProjectInfoSpec;
import librelib.spec.ProjectSpec;
import librelib.spec.ResourceRefs;
import librelib.spec.ResourceSpec;
import librelib.spec.SpecException;
import librelib.spec.SpecValidator;
import librelib.spec.Syntax;
import librelib.spec.TaskSpec;
import librelib.spec.TaskTree;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds a new project from a validated spec, in the order a person would use the GUI: project information and
 * calendar options, calendars, the resource sheet, tasks (outline, durations), assignments, then links.
 */
public final class Builder {

    private final ProjectSpec spec;
    private final PodSession session;
    private final Project project;
    private final Map<String, WorkingCalendar> calendars = new HashMap<>();
    private final Map<TaskTree.Node, NormalTask> tasks = new IdentityHashMap<>();
    private final Map<ResourceRefs.Entry, Resource> resources = new IdentityHashMap<>();
    private String projectCalendarName;

    private Builder(ProjectSpec spec, PodSession session) {
        this.spec = spec;
        this.session = session;
        this.project = session.project();
    }

    /**
     * Validates and builds; the returned session is recalculated but not saved. Spec problems (also those ProjectLibre
     * finds, like a circular link) throw {@link SpecException}.
     */
    public static PodSession build(ProjectSpec spec) throws SpecException, EngineException {
        return build(spec, new java.util.ArrayList<>());
    }

    /**
     * The same, adding the warnings of the spec's {@code steps} (M7) to {@code warnings}: the steps are applied to the
     * built plan like a change set's steps ({@link Applier#apply}), so they are checked only once it exists.
     */
    public static PodSession build(ProjectSpec spec, List<librelib.spec.SpecProblem> warnings)
            throws SpecException, EngineException {
        SpecValidator.require(spec);
        Builder b = new Builder(spec, PodSession.create(spec.project().name().strip()));
        b.session.activate();
        b.projectInfo(spec.project());
        calendarOptions(b.project, spec.calendar());
        b.calendars();
        b.projectCalendar(spec.calendar());
        TaskTree tree = new TaskTree(spec.tasks());
        ResourceRefs refs = new ResourceRefs(spec.resources());
        b.resources(refs);
        b.tasks(tree);
        b.assignments(tree, refs);
        b.links(tree);
        b.session.recalculate();
        if (!spec.steps().isEmpty()) {
            warnings.addAll(Applier.apply(b.session, new librelib.spec.ChangeSet(null, null, null, null, null, null,
                    null, spec.steps())).warnings());
        }
        return b.session;
    }

    private void projectInfo(ProjectInfoSpec p) throws SpecException, EngineException {
        Edits.set(project, "manager", p.manager(), "project.manager");
        Edits.set(project, "notes", p.notes(), "project.notes");
        session.setStart(Times.toMillis(Edits.parse("project.start",
                () -> Syntax.dateTime(p.start(), Syntax.DEFAULT_START))));
    }

    /** Hours per day / week and days per month (Change Working Calendar &gt; Options); also used by the applier. */
    static void calendarOptions(Project project, CalendarSpec c) {
        if (c == null) {
            return;
        }
        CalendarOption options = project.getCalendarOption();
        if (c.hoursPerDay() != null) {
            options.setHoursPerDay(c.hoursPerDay());
        }
        if (c.hoursPerWeek() != null) {
            options.setHoursPerWeek(c.hoursPerWeek());
        }
        if (c.daysPerMonth() != null) {
            options.setDaysPerMonth(c.daysPerMonth());
        }
    }

    private void calendars() throws SpecException {
        for (int i = 0; i < spec.calendars().size(); i++) {
            BaseCalendarSpec c = spec.calendars().get(i);
            String path = "calendars[" + i + "]";
            WorkingCalendar source = c.copyOf() == null ? Calendars.builtin(SpecValidator.STANDARD) : find(c.copyOf());
            WorkingCalendar cal = Calendars.copy(source, c.name());
            Edits.editCalendar(cal, c.week(), c.exceptions(), path);
            Calendars.register(cal);
            calendars.put(c.name(), cal);
        }
    }

    private void projectCalendar(CalendarSpec c) throws SpecException {
        String name = c == null || c.name() == null ? SpecValidator.STANDARD : c.name();
        WorkingCalendar cal = calendars.get(name);
        if (cal == null) {
            // a built-in calendar: the project gets its own copy, which the edits below change
            cal = Calendars.copy(find(name), name);
        }
        if (c != null) {
            Edits.editCalendar(cal, c.week(), c.exceptions(), "calendar");
        }
        project.setWorkCalendar(cal);
        calendars.put(name, cal);
        projectCalendarName = name;
        Calendars.saveAndUpdate(cal);
    }

    private WorkingCalendar find(String name) {
        WorkingCalendar cal = calendars.get(name);
        return cal != null ? cal : Calendars.builtin(name);
    }

    private void tasks(TaskTree tree) throws SpecException, EngineException {
        for (TaskTree.Node n : tree.nodes()) {
            TaskSpec t = n.spec;
            NormalTask task = session.addTask(t.name().strip(), n.parent == null ? null : tasks.get(n.parent));
            tasks.put(n, task);
            Edits.taskFields(task, t, t.isSummary(), n.path);
        }
    }

    /** The resource sheet, row by row, as typed into the GUI's Resource Sheet. */
    private void resources(ResourceRefs refs) throws SpecException, EngineException {
        for (ResourceRefs.Entry e : refs.entries()) {
            ResourceSpec r = e.spec();
            String p = e.path();
            Resource res = Resources.add(project, r.name().strip());
            resources.put(e, res);
            boolean material = r.isMaterial();
            Edits.resourceFields(res, r, material, p);
            // material resources have a calendar too; it schedules their assignments (D46). Default: the project's (D40)
            String calendar = r.calendar() != null ? r.calendar().strip() : projectCalendarName;
            try {
                Resources.setBaseCalendar(res, calendarFor(calendar));
            } catch (EngineException ex) {
                throw new SpecException(p + ".calendar", ex.getMessage());
            }
        }
    }

    /** A calendar by name: a named or the project's calendar, else a private copy of a built-in one (D25, D40). */
    private WorkingCalendar calendarFor(String name) {
        return calendars.computeIfAbsent(name, n -> Calendars.copy(Calendars.builtin(n), n));
    }

    /**
     * Assignments, as the Assign Resources dialog makes them (durations are kept), then the task type, effort
     * driven and fixed cost: a person sets those after assigning, e.g. to change units without changing the duration.
     */
    private void assignments(TaskTree tree, ResourceRefs refs) throws SpecException, EngineException {
        for (TaskTree.Node n : tree.nodes()) {
            TaskSpec t = n.spec;
            if (t.isSummary()) {
                continue;
            }
            NormalTask task = tasks.get(n);
            List<Resources.Unit> units = new ArrayList<>();
            for (int i = 0; i < t.assign().size(); i++) {
                String p = n.path + ".assign[" + i + "]";
                ResourceRefs.ResolvedAssignment a = refs.resolveAssignment(t.assign().get(i));
                boolean material = a.entry().spec().isMaterial();
                units.add(new Resources.Unit(resources.get(a.entry()),
                        Edits.parse(p, () -> Syntax.assignmentUnits(a.parts(), material))));
            }
            try {
                Resources.assign(task, units);
            } catch (EngineException e) {
                throw new SpecException(n.path + ".assign", e.getMessage());
            }
            Edits.taskResourceFields(task, t, n.path);
        }
    }

    private void links(TaskTree tree) throws SpecException, EngineException {
        for (TaskTree.Node n : tree.nodes()) {
            List<String> parts = new ArrayList<>();
            for (String ref : n.spec.after()) {
                parts.add(String.valueOf(tasks.get(tree.resolve(ref.strip()).node()).getId()));
            }
            for (String text : n.spec.predecessors()) {
                Syntax.Link link = Edits.parse(n.path + ".predecessors", () -> Syntax.link(text));
                parts.add(link.toProjectLibre(tasks.get(tree.resolve(link.ref()).node()).getId()));
            }
            if (!parts.isEmpty()) {
                String path = n.path + (n.spec.predecessors().isEmpty() ? ".after" : ".predecessors");
                Edits.set(tasks.get(n), "predecessors", String.join(";", parts), path);
            }
        }
    }
}
