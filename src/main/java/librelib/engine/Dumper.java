package librelib.engine;

import com.projectlibre1.datatype.Duration;
import com.projectlibre1.datatype.TimeUnit;
import com.projectlibre1.options.CalendarOption;
import com.projectlibre1.pm.assignment.Assignment;
import com.projectlibre1.pm.calendar.WorkingCalendar;
import com.projectlibre1.pm.resource.Resource;
import com.projectlibre1.pm.task.NormalTask;
import com.projectlibre1.pm.task.Project;
import com.projectlibre1.pm.task.Task;
import librelib.report.Snapshot;
import librelib.spec.BaseCalendarSpec;
import librelib.spec.CalendarExceptionSpec;
import librelib.spec.CalendarSpec;
import librelib.spec.ProjectInfoSpec;
import librelib.spec.ProjectSpec;
import librelib.spec.ResourceSpec;
import librelib.spec.SpecValidator;
import librelib.spec.Syntax;
import librelib.spec.TaskSpec;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns any {@code .pod} into a spec that {@code build} turns back into the same plan (docs/architecture.md §7.3):
 * the inputs only (durations, links, assignments, rates, calendars), never computed values (dates, work, cost). What
 * the spec format cannot express yet (progress, baselines, constraints, …) is listed in {@link Dump#notes()}.
 */
public final class Dumper {

    /** The spec, and what it leaves out or changes, one sentence each. */
    public record Dump(ProjectSpec spec, List<String> notes) {}

    private static final DateTimeFormatter START = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");

    private final PodSession session;
    private final Project project;
    private final boolean addKeys;
    private final Set<String> notes = new LinkedHashSet<>();
    private final Map<Task, String> taskRefs = new IdentityHashMap<>();
    private final Map<Long, Task> tasksById = new HashMap<>();
    private final Map<Resource, String> resourceRefs = new IdentityHashMap<>();
    private final List<BaseCalendarSpec> calendarSpecs = new ArrayList<>();
    private final Map<String, WorkingCalendar> dumpedCalendars = new HashMap<>();

    private Dumper(PodSession session, boolean addKeys) {
        this.session = session;
        this.project = session.project();
        this.addKeys = addKeys;
    }

    /**
     * @param addKeys give every task and resource without a key one ({@code t<row>}, {@code r<row>}), so that the spec
     *                and later change sets can refer to them; otherwise refs use the exact name (or {@code #row})
     */
    public static Dump dump(PodSession session, boolean addKeys) {
        session.activate();
        Dumper d = new Dumper(session, addKeys);
        ProjectSpec spec = d.run();
        return new Dump(spec, List.copyOf(d.notes));
    }

    private ProjectSpec run() {
        List<Task> tasks = session.tasks();
        List<Resource> resources = session.resources();
        keys(tasks, resources);
        CalendarSpec calendar = projectCalendar();
        List<ResourceSpec> resourceSpecs = new ArrayList<>();
        for (int i = 0; i < resources.size(); i++) {
            resourceSpecs.add(resource(resources.get(i)));
        }
        List<TaskSpec> roots = new ArrayList<>();
        Map<Task, List<Task>> children = new IdentityHashMap<>();
        for (Task t : tasks) {
            Task parent = t.getWbsParentTask();
            if (parent != null) {
                children.computeIfAbsent(parent, k -> new ArrayList<>()).add(t);
            }
        }
        for (Task t : tasks) {
            if (t.getWbsParentTask() == null) {
                roots.add(task(t, children));
            }
        }
        tracking(tasks);
        return new ProjectSpec(projectInfo(), calendar, calendarSpecs, resourceSpecs, roots, null);
    }

    // ---------------------------------------------------------------- keys and refs

    /**
     * Keys come from Text30 (D15). Without a key, a task or resource is referred to by its exact name if that is unique,
     * else by {@code #row}; with {@code addKeys} it gets one.
     */
    private void keys(List<Task> tasks, List<Resource> resources) {
        Set<String> used = new HashSet<>();
        Map<String, Integer> names = new HashMap<>();
        for (Task t : tasks) {
            tasksById.put(t.getId(), t);
            names.merge(t.getName(), 1, Integer::sum);
            String k = validKey(t, used, "task \"" + t.getName() + "\"");
            if (k != null) {
                taskRefs.put(t, k);
            }
        }
        for (int i = 0; i < tasks.size(); i++) {
            Task t = tasks.get(i);
            if (!taskRefs.containsKey(t)) {
                taskRefs.put(t, addKeys ? newKey("t", i + 1, used)
                        : names.get(t.getName()) == 1 && !t.getName().matches("#\\d+") ? t.getName() : "#" + (i + 1));
            }
        }
        used.clear();
        names.clear();
        for (Resource r : resources) {
            names.merge(r.getName(), 1, Integer::sum);
            String k = validKey(r, used, "resource \"" + r.getName() + "\"");
            if (k != null) {
                resourceRefs.put(r, k);
            }
        }
        for (int i = 0; i < resources.size(); i++) {
            Resource r = resources.get(i);
            if (!resourceRefs.containsKey(r)) {
                resourceRefs.put(r, addKeys ? newKey("r", i + 1, used)
                        : names.get(r.getName()) == 1 && !r.getName().matches("#\\d+") ? r.getName() : "#" + (i + 1));
            }
        }
    }

    private String validKey(Object o, Set<String> used, String what) {
        String k = Fields.text(o, Extractor.KEY_FIELD).strip();
        if (k.isEmpty()) {
            return null;
        }
        if (!Syntax.isValidKey(k) || !used.add(k)) {
            notes.add("The Text30 value \"" + k + "\" of " + what + " is not a usable key (one word of letters, digits,"
                    + " _ . -, unique); it is left out.");
            return null;
        }
        return k;
    }

    private static String newKey(String prefix, int row, Set<String> used) {
        String k = prefix + row;
        while (!used.add(k)) {
            k = k + "_";
        }
        return k;
    }

    /** The key written into the spec: only real keys (Text30) or generated ones, never a name or {@code #row}. */
    private String keyOf(Map<?, String> refs, Object o) {
        String ref = refs.get(o);
        return ref != null && Syntax.isValidKey(ref) && (addKeys || Fields.text(o, Extractor.KEY_FIELD).strip()
                .equals(ref)) ? ref : null;
    }

    // ---------------------------------------------------------------- project and calendars

    private ProjectInfoSpec projectInfo() {
        long start = project.getStartConstraint() != 0 ? project.getStartConstraint() : project.getStart();
        return new ProjectInfoSpec(project.getName(), emptyToNull(project.getManager()),
                START.format(Times.fromMillis(start)), emptyToNull(Fields.text(project, "notes")));
    }

    private CalendarSpec projectCalendar() {
        CalendarOption o = project.getCalendarOption() != null ? project.getCalendarOption() : CalendarOption.getInstance();
        WorkingCalendar cal = (WorkingCalendar) project.getWorkCalendar();
        String name = cal.getName();
        Map<String, List<String>> week = Map.of();
        List<CalendarExceptionSpec> exceptions = List.of();
        if (SpecValidator.BUILTIN_CALENDARS.contains(name)) {
            // the project's own copy of a built-in calendar: its edits go into calendar.week / calendar.exceptions
            week = weekDiff(cal, Calendars.builtin(name));
            exceptions = exceptions(cal);
        } else {
            namedCalendar(cal);
        }
        dumpedCalendars.put(name, cal);
        return new CalendarSpec(SpecValidator.STANDARD.equals(name) ? null : name, o.getHoursPerDay(),
                o.getHoursPerWeek(), o.getDaysPerMonth(), week, exceptions);
    }

    /** A named calendar as a {@code calendars} entry: a copy of the built-in one with the closest week. */
    private void namedCalendar(WorkingCalendar cal) {
        WorkingCalendar best = null;
        int bestDiff = Integer.MAX_VALUE;
        for (String b : SpecValidator.BUILTIN_CALENDARS) {
            int diff = weekDiff(cal, Calendars.builtin(b)).size();
            if (diff < bestDiff) {
                bestDiff = diff;
                best = Calendars.builtin(b);
            }
        }
        calendarSpecs.add(new BaseCalendarSpec(cal.getName(),
                SpecValidator.STANDARD.equals(best.getName()) ? null : best.getName(), weekDiff(cal, best),
                exceptions(cal)));
    }

    private static Map<String, List<String>> weekDiff(WorkingCalendar cal, WorkingCalendar base) {
        Map<String, List<String>> mine = Calendars.week(cal);
        Map<String, List<String>> theirs = Calendars.week(base);
        Map<String, List<String>> diff = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> e : mine.entrySet()) {
            if (!e.getValue().equals(theirs.get(e.getKey()))) {
                diff.put(e.getKey(), e.getValue());
            }
        }
        return diff;
    }

    private List<CalendarExceptionSpec> exceptions(WorkingCalendar cal) {
        List<CalendarExceptionSpec> result = new ArrayList<>();
        int artifacts = 0;
        for (Snapshot.CalendarException x : Calendars.exceptions(cal)) {
            if (Boolean.TRUE.equals(x.artifact())) {
                artifacts++;
                continue;
            }
            result.add(x.working() ? new CalendarExceptionSpec(x.date(), x.to(), x.hours(), null)
                    : new CalendarExceptionSpec(x.date(), x.to(), null, false));
        }
        if (artifacts > 0) {
            notes.add("Calendar \"" + cal.getName() + "\": " + artifacts + " exception(s) that do not start at midnight"
                    + " (left behind by ProjectLibre's time-zone-shifted XML import) are left out. Dates and costs stay"
                    + " the same, but ProjectLibre counted some durations with them, so tasks over those days may show"
                    + " a different duration (D47).");
        }
        return result;
    }

    /** The base calendar of a work resource: null when it is the project calendar; a named one is dumped once. */
    private String resourceCalendar(Resource r) {
        if (!(r.getBaseCalendar() instanceof WorkingCalendar cal)) {
            return null;
        }
        String name = cal.getName();
        WorkingCalendar projectCal = (WorkingCalendar) project.getWorkCalendar();
        if (name.equals(projectCal.getName())) {
            return null; // PodSession.open links it to the project calendar (D48)
        }
        if (SpecValidator.BUILTIN_CALENDARS.contains(name)) {
            if (!sameDays(cal, Calendars.builtin(name))) {
                notes.add("Resource \"" + r.getName() + "\" uses an edited \"" + name + "\" calendar; a built-in name"
                        + " cannot carry edits in a spec (D40), so the spec uses the built-in one.");
            }
            return name;
        }
        WorkingCalendar dumped = dumpedCalendars.get(name);
        if (dumped == null) {
            namedCalendar(cal);
            dumpedCalendars.put(name, cal);
        } else if (dumped != cal && !sameDays(dumped, cal)) {
            notes.add("Two different calendars are named \"" + name + "\"; the spec keeps the first one.");
        }
        return name;
    }

    private static boolean sameDays(WorkingCalendar a, WorkingCalendar b) {
        return Calendars.week(a).equals(Calendars.week(b)) && Calendars.exceptions(a).equals(Calendars.exceptions(b));
    }

    // ---------------------------------------------------------------- resources

    private ResourceSpec resource(Resource r) {
        boolean material = !r.isLabor();
        String name = r.getName();
        String initials = emptyToNull(Fields.text(r, "initials"));
        if (initials != null && !name.isEmpty() && initials.equals(name.substring(0, 1))) {
            initials = null; // ProjectLibre's default: the first letter
        }
        String maxUnits = material ? null : emptyToNull(Fields.text(r, "maximumUnits"));
        if ("100%".equals(maxUnits)) {
            maxUnits = null;
        }
        String standard = nonZeroRate(Extractor.rate(Fields.text(r, "standardRate")));
        String overtime = material ? null : nonZeroRate(Extractor.rate(Fields.text(r, "overtimeRate")));
        double costPerUse = Fields.number(r, "costPerUse");
        String accrue = Extractor.specForm(Fields.text(r, "accrueAt"));
        // material resources too: their calendar schedules their assignments (D46)
        String calendar = resourceCalendar(r);
        return new ResourceSpec(keyOf(resourceRefs, r), name, material ? "material" : null, initials,
                emptyToNull(Fields.text(r, "group")), emptyToNull(Fields.text(r, "emailAddress")),
                material ? emptyToNull(Fields.text(r, "materialLabel")) : null, maxUnits, standard, overtime,
                costPerUse == 0 ? null : costPerUse, "prorated".equals(accrue) ? null : accrue, calendar,
                emptyToNull(Fields.text(r, "notes")));
    }

    private static String nonZeroRate(String rate) {
        return rate == null || rate.matches("0(/\\w+)?") ? null : rate;
    }

    // ---------------------------------------------------------------- tasks

    private TaskSpec task(Task t, Map<Task, List<Task>> children) {
        List<TaskSpec> subs = new ArrayList<>();
        for (Task c : children.getOrDefault(t, List.of())) {
            subs.add(task(c, children));
        }
        boolean summary = !subs.isEmpty();
        String duration = null;
        Boolean milestone = null;
        List<String> assign = List.of();
        String type = null;
        Boolean effortDriven = null;
        Double fixedCost = null;
        String accrual = null;
        if (!summary && t instanceof NormalTask nt) {
            duration = duration(nt);
            if (Fields.bool(nt, "markTaskAsMilestone") && !Duration.isZero(nt.getDuration())) {
                milestone = true;
            }
            assign = assignments(nt);
            type = Extractor.specForm(Fields.text(nt, "taskType"));
            if ("fixed_units".equals(type)) {
                type = null;
            }
            if (!Fields.bool(nt, "effortDriven") && !"fixed_work".equals(type)) {
                effortDriven = false;
            }
            double fc = Fields.number(nt, "fixedCost");
            if (fc != 0) {
                fixedCost = fc;
                accrual = Extractor.specForm(Fields.text(nt, "fixedCostAccrual"));
                if ("end".equals(accrual)) {
                    accrual = null;
                }
            }
        } else if (summary && t instanceof NormalTask nt && !Resources.assignments(nt).isEmpty()) {
            notes.add("Summary task \"" + t.getName() + "\" has assignments; a spec assigns resources to leaf tasks"
                    + " only, so they are left out.");
        }
        List<String> after = new ArrayList<>();
        List<String> predecessors = new ArrayList<>();
        links(t, after, predecessors);
        return new TaskSpec(keyOf(taskRefs, t), t.getName(), duration, null, milestone,
                emptyToNull(Fields.text(t, "wbs")), emptyToNull(Fields.text(t, "notes")), after, predecessors, assign,
                type, effortDriven, fixedCost, accrual, Tracking.constraintOf(t), deadline(t), subs);
    }

    /** The deadline's day (ProjectLibre keeps the end of that day), or null. */
    private static String deadline(Task t) {
        Long d = Fields.date(t, "deadline");
        return d == null ? null : Times.fromMillis(d).toLocalDate().toString();
    }

    private static final Map<Integer, String> UNITS = Map.of(
            TimeUnit.MINUTES, "min", TimeUnit.HOURS, "h", TimeUnit.DAYS, "d", TimeUnit.WEEKS, "w",
            TimeUnit.MONTHS, "mo");

    /** {@code 4.75d}, {@code 5d?}, {@code 16h}, {@code 0d}: the value in the unit ProjectLibre shows it in. */
    private String duration(NormalTask t) {
        long d = t.getDuration();
        int type = Duration.getEffectiveType(d);
        String unit = UNITS.get(type);
        double value;
        if (unit == null) {
            // elapsed or other units: the spec has working time only
            notes.add("Task \"" + t.getName() + "\" has an elapsed or unusual duration (" + Fields.text(t, "duration")
                    + "); the spec gives its working time in hours.");
            unit = "h";
            value = Duration.millis(d) / 3_600_000.0;
        } else {
            value = Duration.getValue(d);
        }
        return number(value) + unit + (Duration.isEstimated(d) ? "?" : "");
    }

    /** Up to 4 decimals: durations entered as 4.75d stay 4.75d, computed ones stay close. */
    private static String number(double v) {
        double rounded = Math.round(v * 10_000) / 10_000.0;
        return Syntax.number(rounded);
    }

    private List<String> assignments(NormalTask t) {
        List<String> result = new ArrayList<>();
        for (Assignment a : Resources.assignments(t)) {
            Resource r = a.getResource();
            String ref = resourceRefs.get(r);
            double units = a.getUnits();
            if (Math.abs(units - 1) < 1e-9) {
                result.add(ref);
            } else {
                result.add(ref + " " + (r.isLabor() ? number(units * 100) + "%" : number(units)));
            }
        }
        return result;
    }

    private static final Pattern LINK = Pattern.compile("(\\d+)(FS|SS|FF|SF)?(?:([+-])\\s*(.+))?");
    private static final Pattern LAG = Pattern.compile("([0-9.,]+)\\s*(e?)(min|minute|minutes|mins|h|hr|hrs|hour|hours"
            + "|d|day|days|w|wk|wks|week|weeks|mo|mon|mons|month|months|%)\\??");

    /** Plain finish-to-start links go to {@code after}; if any link has a type or lag, all go to {@code predecessors}. */
    private void links(Task t, List<String> after, List<String> predecessors) {
        String text = Fields.text(t, "predecessors");
        if (text.isBlank()) {
            return;
        }
        List<String> plain = new ArrayList<>();
        List<String> full = new ArrayList<>();
        boolean allPlain = true;
        for (String part : text.split(";")) {
            String p = part.strip();
            Matcher m = LINK.matcher(p);
            if (!m.matches() || !tasksById.containsKey(Long.parseLong(m.group(1)))) {
                notes.add("Task \"" + t.getName() + "\": the link \"" + p + "\" could not be read; it is left out.");
                continue;
            }
            String ref = taskRefs.get(tasksById.get(Long.parseLong(m.group(1))));
            String linkType = m.group(2) == null ? "FS" : m.group(2);
            String lag = m.group(3) == null ? null : m.group(3) + lag(m.group(4), t, p);
            plain.add(ref);
            boolean isPlain = "FS".equals(linkType) && lag == null;
            allPlain &= isPlain;
            full.add(isPlain ? ref : ref + " " + linkType + (lag == null ? "" : lag));
        }
        if (allPlain) {
            after.addAll(plain);
        } else {
            predecessors.addAll(full);
        }
    }

    private String lag(String text, Task t, String link) {
        Matcher m = LAG.matcher(text.strip().toLowerCase(Locale.ROOT));
        if (!m.matches()) {
            notes.add("Task \"" + t.getName() + "\": the lag of \"" + link + "\" could not be read; it is left out.");
            return "0d";
        }
        if (!m.group(2).isEmpty()) {
            notes.add("Task \"" + t.getName() + "\": the link \"" + link + "\" has an elapsed lag; the spec uses"
                    + " working time.");
        }
        String unit = switch (m.group(3)) {
            case "min", "minute", "minutes", "mins" -> "min";
            case "h", "hr", "hrs", "hour", "hours" -> "h";
            case "w", "wk", "wks", "week", "weeks" -> "w";
            case "mo", "mon", "mons", "month", "months" -> "mo";
            case "%" -> "%";
            default -> "d";
        };
        return number(Double.parseDouble(m.group(1).replace(",", ""))) + unit;
    }

    // ---------------------------------------------------------------- what the spec does not carry

    private void tracking(List<Task> tasks) {
        int progress = 0;
        int baseline = 0;
        int calendars = 0;
        for (Task t : tasks) {
            if (Fields.number(t, "percentComplete") > 0 || Fields.date(t, "actualStart") != null) {
                progress++;
            }
            if (Fields.date(t, "baselineStart") != null) {
                baseline++;
            }
            if (!Fields.text(t, "taskCalendar").isBlank()) {
                calendars++;
            }
        }
        if (progress > 0) {
            notes.add("Progress (% complete, actual dates) on " + progress + " task(s) is left out: a dump rebuilds the"
                    + " plan with its current durations; enter progress with steps or apply (docs/architecture.md §7.4).");
        }
        if (baseline > 0) {
            notes.add("The baseline (" + baseline + " task(s)) is left out: it is a copy of an earlier plan, which the"
                    + " spec does not hold; save it again with steps: [{baseline: save}] if the plan is the baseline.");
        }
        if (calendars > 0) {
            notes.add("Task calendars (" + calendars + " task(s)) are not part of a spec; they are left out.");
        }
    }

    private static String emptyToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
