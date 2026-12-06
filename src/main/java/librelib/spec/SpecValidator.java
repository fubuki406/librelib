package librelib.spec;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Checks a spec before anything is built: required fields, the mini-syntax, refs, calendar consistency.
 * Errors stop the build; warnings are printed.
 */
public final class SpecValidator {

    /** ProjectLibre's built-in base calendars (en_US names). */
    public static final List<String> BUILTIN_CALENDARS = List.of("Standard", "24 Hours", "Night Shift");

    /** Default project calendar. */
    public static final String STANDARD = "Standard";

    /** Longest accepted exception range, in days. */
    static final int MAX_RANGE_DAYS = 366;

    final List<SpecProblem> problems = new ArrayList<>();

    SpecValidator() {}

    /** All problems found, errors and warnings, in spec order. */
    public static List<SpecProblem> validate(ProjectSpec spec) {
        SpecValidator v = new SpecValidator();
        v.check(spec);
        return List.copyOf(v.problems);
    }

    /** Throws if the spec has errors; returns the warnings otherwise. */
    public static List<SpecProblem> require(ProjectSpec spec) throws SpecException {
        List<SpecProblem> all = validate(spec);
        if (all.stream().anyMatch(SpecProblem::error)) {
            throw new SpecException(all);
        }
        return all;
    }

    void error(String path, String message) {
        problems.add(SpecProblem.error(path, message));
    }

    void warning(String path, String message) {
        problems.add(SpecProblem.warning(path, message));
    }

    private void check(ProjectSpec spec) {
        checkProject(spec.project());
        Set<String> calendarNames = checkCalendars(spec);
        checkProjectCalendar(spec.calendar(), calendarNames);
        ResourceRefs resources = new ResourceRefs(spec.resources());
        checkResources(spec, resources, calendarNames);
        checkTasks(new TaskTree(spec.tasks()), resources);
    }

    // ---------------------------------------------------------------- project

    private void checkProject(ProjectInfoSpec p) {
        if (p == null) {
            error("project", "required: give at least name and start");
            return;
        }
        if (blank(p.name())) {
            error("project.name", "required");
        }
        if (blank(p.start())) {
            error("project.start", "required, e.g. 2026-10-06T08:00");
        } else {
            try {
                Syntax.dateTime(p.start(), Syntax.DEFAULT_START);
            } catch (Syntax.SyntaxException e) {
                error("project.start", e.getMessage());
            }
        }
    }

    // ---------------------------------------------------------------- calendars

    /** Checks {@code calendars}; returns the names of all calendars a spec may refer to. */
    private Set<String> checkCalendars(ProjectSpec spec) {
        Set<String> known = new HashSet<>(BUILTIN_CALENDARS);
        String projectCalendar = spec.calendar() == null || spec.calendar().name() == null
                ? STANDARD : spec.calendar().name();
        Set<String> used = new HashSet<>(Set.of(projectCalendar));
        for (ResourceSpec r : spec.resources()) {
            if (r != null && r.calendar() != null) {
                used.add(r.calendar().strip());
            }
        }
        for (int i = 0; i < spec.calendars().size(); i++) {
            BaseCalendarSpec c = spec.calendars().get(i);
            String path = "calendars[" + i + "]";
            if (c == null) {
                error(path, "empty entry");
                continue;
            }
            if (blank(c.name())) {
                error(path + ".name", "required");
            } else if (BUILTIN_CALENDARS.contains(c.name())) {
                error(path + ".name", "\"" + c.name() + "\" is a built-in calendar; choose another name"
                        + " (to change the project's copy of it, use calendar.week / calendar.exceptions)");
            } else if (known.contains(c.name())) {
                error(path + ".name", "duplicate calendar name \"" + c.name() + "\"");
            }
            if (c.copyOf() != null && !known.contains(c.copyOf())) {
                error(path + ".copy_of", "unknown calendar \"" + c.copyOf() + "\" (use a built-in one: "
                        + String.join(", ", BUILTIN_CALENDARS) + ", or one listed earlier)");
            }
            checkWeek(path + ".week", c.week());
            checkExceptions(path + ".exceptions", c.exceptions());
            if (!blank(c.name()) && known.add(c.name())) {
                if (!used.contains(c.name())) {
                    warning(path, "calendar \"" + c.name() + "\" is not used by the project or a resource;"
                            + " ProjectLibre saves only calendars that the project, a task or a resource uses");
                }
            }
        }
        return known;
    }

    private void checkProjectCalendar(CalendarSpec c, Set<String> known) {
        if (c == null) {
            return;
        }
        if (c.name() != null && !known.contains(c.name())) {
            error("calendar.name", "unknown calendar \"" + c.name() + "\" (built-in: "
                    + String.join(", ", BUILTIN_CALENDARS) + ", or define it under calendars)");
        }
        positive("calendar.hours_per_day", c.hoursPerDay(), 24);
        positive("calendar.hours_per_week", c.hoursPerWeek(), 168);
        positive("calendar.days_per_month", c.daysPerMonth(), 31);
        checkWeek("calendar.week", c.week());
        checkExceptions("calendar.exceptions", c.exceptions());
    }

    void positive(String path, Double value, double max) {
        if (value != null && (value <= 0 || value > max || value.isNaN())) {
            error(path, "must be greater than 0 and at most " + Syntax.number(max));
        }
    }

    void checkWeek(String path, Map<String, List<String>> week) {
        Set<DayOfWeek> seen = EnumSet.noneOf(DayOfWeek.class);
        Set<DayOfWeek> off = EnumSet.noneOf(DayOfWeek.class);
        for (Map.Entry<String, List<String>> e : week.entrySet()) {
            String p = path + "." + e.getKey();
            Set<DayOfWeek> days;
            try {
                days = Syntax.days(e.getKey());
            } catch (Syntax.SyntaxException ex) {
                error(p, ex.getMessage());
                continue;
            }
            for (DayOfWeek d : days) {
                if (!seen.add(d)) {
                    error(p, Syntax.dayKey(d) + " is given more than once");
                }
            }
            List<String> hours = e.getValue() == null ? List.of() : e.getValue();
            if (Syntax.isOff(hours)) {
                off.addAll(days);
            } else {
                hours(p, hours);
            }
        }
        if (off.size() == 7) {
            error(path, "a calendar needs at least one working week day");
        }
    }

    private void checkExceptions(String path, List<CalendarExceptionSpec> exceptions) {
        checkExceptions(path, exceptions, false);
    }

    /** {@code allowReset}: change sets may remove an exception ({@code reset: true}); a new plan has none to remove. */
    void checkExceptions(String path, List<CalendarExceptionSpec> exceptions, boolean allowReset) {
        Map<LocalDate, String> days = new HashMap<>();
        for (int i = 0; i < exceptions.size(); i++) {
            CalendarExceptionSpec x = exceptions.get(i);
            String p = path + "[" + i + "]";
            if (x == null) {
                error(p, "empty entry");
                continue;
            }
            LocalDate from;
            LocalDate to;
            try {
                if (blank(x.date())) {
                    error(p + ".date", "required, e.g. 2026-10-14");
                    continue;
                }
                from = Syntax.date(x.date());
                to = x.to() == null ? from : Syntax.date(x.to());
            } catch (Syntax.SyntaxException e) {
                error(p, e.getMessage());
                continue;
            }
            if (to.isBefore(from)) {
                error(p + ".to", "is before date");
                continue;
            }
            if (java.time.temporal.ChronoUnit.DAYS.between(from, to) >= MAX_RANGE_DAYS) {
                error(p + ".to", "ranges are limited to " + MAX_RANGE_DAYS + " days");
                continue;
            }
            boolean hasHours = x.hours() != null && !Syntax.isOff(x.hours());
            if (x.reset() != null && !allowReset) {
                error(p + ".reset", "reset is for change sets (librelib apply); a new plan has no exception to remove");
            } else if (Boolean.TRUE.equals(x.reset())) {
                if (x.hours() != null || x.working() != null) {
                    error(p, "reset: true removes the exception; do not give hours or working with it");
                }
            } else if (Boolean.FALSE.equals(x.working()) && hasHours) {
                error(p, "working: false contradicts the hours given");
            } else if (!Boolean.FALSE.equals(x.working()) && !hasHours && x.hours() == null) {
                error(p, "give hours (e.g. [\"08:00-12:00\", \"13:00-16:00\"]) or working: false");
            } else if (hasHours) {
                hours(p + ".hours", x.hours());
            }
            for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
                String previous = days.putIfAbsent(d, p);
                if (previous != null) {
                    error(p, d + " is already set by " + previous);
                    break;
                }
            }
        }
    }

    private void hours(String path, List<String> ranges) {
        try {
            Syntax.hours(ranges);
        } catch (Syntax.SyntaxException e) {
            error(path, e.getMessage());
        }
    }

    // ---------------------------------------------------------------- resources

    private void checkResources(ProjectSpec spec, ResourceRefs refs, Set<String> calendars) {
        for (int i = 0; i < spec.resources().size(); i++) {
            if (spec.resources().get(i) == null) {
                error("resources[" + i + "]", "empty entry");
            }
        }
        // Resources follow the project calendar by default (D40). When ProjectLibre opens a file it re-links resource
        // calendars by name, and a built-in name finds the JVM's own, unedited calendar: edits of a built-in project
        // calendar would be lost for the resources' work (ProjectLibre's own files behave the same).
        CalendarSpec c = spec.calendar();
        String projectCalendar = c == null || c.name() == null ? STANDARD : c.name().strip();
        boolean editedBuiltin = c != null && BUILTIN_CALENDARS.contains(projectCalendar)
                && (!c.week().isEmpty() || !c.exceptions().isEmpty());
        if (editedBuiltin && refs.entries().stream().anyMatch(e -> e.spec().calendar() == null
                || projectCalendar.equals(e.spec().calendar().strip()))) {
            warning("calendar", "the project calendar is the built-in \"" + projectCalendar + "\" with week or"
                    + " exception edits, and resources use it: when ProjectLibre opens the file it links resources to"
                    + " its own unedited \"" + projectCalendar + "\", so their work would ignore these edits."
                    + " Put the edits in a named calendar (calendars: [{name: …, exceptions: …}]) and use it as"
                    + " calendar.name");
        }
        Map<String, String> keys = new HashMap<>();
        Map<String, String> names = new HashMap<>();
        for (ResourceRefs.Entry e : refs.entries()) {
            ResourceSpec r = e.spec();
            String p = e.path();
            if (blank(r.name())) {
                error(p + ".name", "required");
            } else {
                String previous = names.putIfAbsent(r.name().strip(), p);
                if (previous != null) {
                    warning(p + ".name", "the name \"" + r.name().strip() + "\" is also used by " + previous
                            + "; assign them by key (the GUI's Resource Names column cannot tell them apart)");
                }
            }
            if (r.key() != null) {
                if (!Syntax.isValidKey(r.key())) {
                    error(p + ".key", "keys are one word of letters, digits, _ . - (got \"" + r.key() + "\")");
                } else if (keys.putIfAbsent(r.key(), p) != null) {
                    error(p + ".key", "duplicate key \"" + r.key() + "\" (also at " + keys.get(r.key()) + ")");
                }
            }
            checkResourceFields(p, r, r.isMaterial(), calendars);
        }
    }

    /**
     * The resource-sheet fields of one resource (not name or key). {@code material} is the resource's type after the
     * change (a change set may update a material resource without repeating its type).
     */
    void checkResourceFields(String p, ResourceSpec r, boolean material, Set<String> calendars) {
        {
            if (r.type() != null) {
                syntax(p + ".type", () -> Syntax.resourceType(r.type()));
            }
            if (material) {
                for (String f : workOnly(r)) {
                    error(p + "." + f, "material resources have no " + f.replace('_', ' ')
                            + " (it applies to work resources)");
                }
            } else if (r.materialLabel() != null) {
                error(p + ".material_label", "only material resources have a material label");
            }
            if (r.maxUnits() != null && !material) {
                syntax(p + ".max_units", () -> Syntax.percent(r.maxUnits()));
            }
            if (r.standardRate() != null) {
                syntax(p + ".standard_rate", () -> Syntax.rate(r.standardRate(), material));
            }
            if (r.overtimeRate() != null && !material) {
                syntax(p + ".overtime_rate", () -> Syntax.rate(r.overtimeRate(), false));
            }
            syntax(p + ".cost_per_use", () -> {
                Syntax.money(r.costPerUse());
                return null;
            });
            if (r.accrueAt() != null) {
                syntax(p + ".accrue_at", () -> Syntax.accrual(r.accrueAt()));
            }
            if (r.calendar() != null && !calendars.contains(r.calendar().strip())) {
                error(p + ".calendar", "unknown calendar \"" + r.calendar() + "\" (built-in: "
                        + String.join(", ", BUILTIN_CALENDARS) + ", or define it under calendars)");
            }
        }
    }

    private static List<String> workOnly(ResourceSpec r) {
        List<String> fields = new ArrayList<>();
        if (r.maxUnits() != null) {
            fields.add("max_units");
        }
        if (r.overtimeRate() != null) {
            fields.add("overtime_rate");
        }
        return fields;
    }

    interface Check {
        Object run() throws Syntax.SyntaxException;
    }

    interface ValueCheck<T> {
        T run() throws Syntax.SyntaxException;
    }

    /** The parsed value, or null after reporting the problem at {@code path}. */
    <T> T syntaxValue(String path, ValueCheck<T> check) {
        try {
            return check.run();
        } catch (Syntax.SyntaxException e) {
            error(path, e.getMessage());
            return null;
        }
    }

    void syntax(String path, Check check) {
        try {
            check.run();
        } catch (Syntax.SyntaxException e) {
            error(path, e.getMessage());
        }
    }

    // ---------------------------------------------------------------- tasks

    private void checkTasks(TaskTree tree, ResourceRefs resources) {
        Map<String, String> keys = new HashMap<>();
        for (TaskTree.Node n : tree.nodes()) {
            TaskSpec t = n.spec;
            if (blank(t.name())) {
                error(n.path + ".name", "required");
            }
            if (t.key() != null) {
                if (!Syntax.isValidKey(t.key())) {
                    error(n.path + ".key", "keys are one word of letters, digits, _ . - (got \"" + t.key() + "\")");
                } else if (keys.putIfAbsent(t.key(), n.path) != null) {
                    error(n.path + ".key", "duplicate key \"" + t.key() + "\" (also at " + keys.get(t.key()) + ")");
                }
            }
            if (t.isSummary()) {
                for (String f : summaryOnlyViolations(t)) {
                    error(n.path + "." + f, "a summary task (with children) takes its dates, work and cost from its children;"
                            + " remove " + f);
                }
            } else {
                if (t.duration() != null) {
                    syntax(n.path + ".duration", () -> Syntax.duration(t.duration()));
                }
                checkTaskResourceFields(n);
                checkAssignments(n, resources);
                checkConstraint(n.path + ".constraint", t.constraint());
            }
            checkDeadline(n.path + ".deadline", t.deadline());
        }
        for (TaskTree.Node n : tree.nodes()) {
            checkLinks(tree, n);
        }
    }

    private void checkTaskResourceFields(TaskTree.Node n) {
        checkTaskResourceFields(n.path, n.spec);
    }

    /** Task type, effort driven and fixed cost of a leaf task at {@code path}. */
    void checkTaskResourceFields(String path, TaskSpec t) {
        String type = null;
        if (t.type() != null) {
            try {
                type = Syntax.taskType(t.type());
            } catch (Syntax.SyntaxException e) {
                error(path + ".type", e.getMessage());
            }
        }
        if ("Fixed Work".equals(type) && Boolean.FALSE.equals(t.effortDriven())) {
            error(path + ".effort_driven", "a fixed_work task is always effort driven in ProjectLibre;"
                    + " remove effort_driven: false or choose another type");
        }
        syntax(path + ".fixed_cost", () -> {
            Syntax.money(t.fixedCost());
            return null;
        });
        if (t.fixedCostAccrual() != null) {
            syntax(path + ".fixed_cost_accrual", () -> Syntax.accrual(t.fixedCostAccrual()));
        }
    }

    /** A constraint (M7): a known type, a date for every type but asap and alap, none for those two. */
    void checkConstraint(String path, ConstraintSpec c) {
        if (c == null) {
            return;
        }
        if (c.type() == null) {
            error(path + ".type", "required (asap, alap, must_start_on, …)");
            return;
        }
        int type;
        try {
            type = Syntax.constraintType(c.type());
        } catch (Syntax.SyntaxException e) {
            error(path + ".type", e.getMessage());
            return;
        }
        if (Syntax.constraintNeedsDate(type) && c.date() == null) {
            error(path + ".date", "required for " + Syntax.CONSTRAINT_TYPES.get(type));
        } else if (!Syntax.constraintNeedsDate(type) && c.date() != null) {
            error(path + ".date", Syntax.CONSTRAINT_TYPES.get(type) + " takes no date; remove it");
        } else if (c.date() != null) {
            syntax(path + ".date", () -> Syntax.constraintDate(c.date(), type));
        }
    }

    /** A deadline (M7): a date. */
    void checkDeadline(String path, String deadline) {
        if (deadline != null) {
            syntax(path, () -> Syntax.dateTime(deadline, java.time.LocalTime.MIDNIGHT));
        }
    }

    private void checkAssignments(TaskTree.Node n, ResourceRefs resources) {
        Set<ResourceRefs.Entry> seen = new HashSet<>();
        for (int i = 0; i < n.spec.assign().size(); i++) {
            String text = n.spec.assign().get(i);
            String p = n.path + ".assign[" + i + "]";
            if (text == null || text.isBlank()) {
                error(p, "empty assignment");
                continue;
            }
            ResourceRefs.ResolvedAssignment a = resources.resolveAssignment(text);
            if (a.entry() == null) {
                error(p, a.error());
                continue;
            }
            if (!seen.add(a.entry())) {
                error(p, "resource " + a.entry().label() + " is assigned twice");
                continue;
            }
            syntax(p, () -> Syntax.assignmentUnits(a.parts(), a.entry().spec().isMaterial()));
        }
    }

    private static List<String> summaryOnlyViolations(TaskSpec t) {
        List<String> fields = new ArrayList<>();
        if (t.duration() != null) {
            fields.add("duration");
        }
        if (t.estimated() != null) {
            fields.add("estimated");
        }
        if (t.milestone() != null) {
            fields.add("milestone");
        }
        // ProjectLibre assigns resources to leaf tasks only; type, effort and fixed cost belong with them
        if (!t.assign().isEmpty()) {
            fields.add("assign");
        }
        if (t.type() != null) {
            fields.add("type");
        }
        if (t.effortDriven() != null) {
            fields.add("effort_driven");
        }
        if (t.fixedCost() != null) {
            fields.add("fixed_cost");
        }
        if (t.fixedCostAccrual() != null) {
            fields.add("fixed_cost_accrual");
        }
        if (t.constraint() != null) {
            fields.add("constraint"); // ProjectLibre schedules summary tasks from their sub-tasks
        }
        return fields;
    }

    private void checkLinks(TaskTree tree, TaskTree.Node n) {
        Set<TaskTree.Node> seen = new HashSet<>();
        List<String> all = new ArrayList<>();
        List<String> paths = new ArrayList<>();
        for (int i = 0; i < n.spec.after().size(); i++) {
            String ref = n.spec.after().get(i);
            all.add(ref == null ? "" : ref);
            paths.add(n.path + ".after[" + i + "]");
        }
        for (int i = 0; i < n.spec.predecessors().size(); i++) {
            String ref = n.spec.predecessors().get(i);
            all.add(ref == null ? "" : ref);
            paths.add(n.path + ".predecessors[" + i + "]");
        }
        for (int i = 0; i < all.size(); i++) {
            String text = all.get(i);
            String p = paths.get(i);
            Syntax.Link link;
            try {
                link = p.contains(".after[") ? new Syntax.Link(text.strip(), Syntax.LinkType.FS, null)
                        : Syntax.link(text);
            } catch (Syntax.SyntaxException e) {
                error(p, e.getMessage());
                continue;
            }
            TaskTree.Resolved r = tree.resolve(link.ref());
            if (r.node() == null) {
                error(p, r.error());
                continue;
            }
            TaskTree.Node pred = r.node();
            if (pred == n) {
                error(p, "a task cannot depend on itself");
            } else if (n.isDescendantOf(pred) || pred.isDescendantOf(n)) {
                error(p, "a summary task and its own sub-task cannot be linked (" + pred.label() + ")");
            } else if (!seen.add(pred)) {
                error(p, "duplicate predecessor " + pred.label());
            }
        }
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
