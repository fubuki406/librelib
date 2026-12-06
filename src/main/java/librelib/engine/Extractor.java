package librelib.engine;

import com.projectlibre1.datatype.Duration;
import com.projectlibre1.options.CalendarOption;
import com.projectlibre1.pm.calendar.HasCalendar;
import com.projectlibre1.pm.calendar.WorkCalendar;
import com.projectlibre1.pm.calendar.WorkingCalendar;
import com.projectlibre1.pm.assignment.Assignment;
import com.projectlibre1.pm.resource.Resource;
import com.projectlibre1.pm.task.NormalTask;
import com.projectlibre1.pm.task.Project;
import com.projectlibre1.pm.task.Task;
import librelib.report.Snapshot;
import librelib.spec.Syntax;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads computed values out of a session into plain records (no ProjectLibre types leak out). */
public final class Extractor {

    /** The custom field that stores spec keys (docs/decisions.md D15). */
    public static final String KEY_FIELD = "customText30";

    /** Which sections to read. */
    public record Sections(boolean project, boolean statistics, boolean tasks, boolean resources,
                           boolean assignments, boolean calendars) {
        public static final Sections ALL = new Sections(true, true, true, true, true, true);
        public static final Sections NONE = new Sections(false, false, false, false, false, false);

        public Sections withProject() {
            return new Sections(true, statistics, tasks, resources, assignments, calendars);
        }

        public Sections withTasks() {
            return new Sections(project, statistics, true, resources, assignments, calendars);
        }
    }

    private Extractor() {}

    public static Snapshot snapshot(PodSession session, Sections s) {
        session.activate();
        Project p = session.project();
        return new Snapshot(
                s.project() ? projectInfo(session) : null,
                s.statistics() ? statistics(p) : null,
                s.tasks() ? tasks(session) : null,
                s.resources() ? resources(session) : null,
                s.assignments() ? assignments(session) : null,
                s.calendars() ? calendars(session) : null,
                null);
    }

    static Snapshot.ProjectInfo projectInfo(PodSession session) {
        Project p = session.project();
        CalendarOption o = p.getCalendarOption() != null ? p.getCalendarOption() : CalendarOption.getInstance();
        WorkCalendar cal = p.getWorkCalendar();
        return new Snapshot.ProjectInfo(
                p.getName(), emptyToNull(p.getManager()), emptyToNull(Fields.text(p, "notes")),
                Times.format(p.getStart()), Times.format(p.getEnd()),
                cal == null ? null : ((WorkingCalendar) cal).getName(),
                o.getHoursPerDay(), o.getHoursPerWeek(), o.getDaysPerMonth(),
                session.tasks().size(), session.resourceCount(), statusDate(p));
    }

    static Snapshot.Statistics statistics(Project p) {
        return new Snapshot.Statistics(
                date(p, "start"), date(p, "finish"),
                date(p, "baselineStart"), date(p, "baselineFinish"),
                date(p, "actualStart"), date(p, "actualFinish"),
                text(p, "duration"), text(p, "baselineDuration"), text(p, "actualDuration"), text(p, "remainingDuration"),
                text(p, "work"), text(p, "baselineWork"), text(p, "actualWork"), text(p, "remainingWork"),
                Fields.number(p, "cost"), Fields.number(p, "baselineCost"),
                Fields.number(p, "actualCost"), Fields.number(p, "remainingCost"));
    }

    static List<Snapshot.TaskRow> tasks(PodSession session) {
        List<Snapshot.TaskRow> rows = new ArrayList<>();
        List<Integer> counters = new ArrayList<>();
        for (Task t : session.tasks()) {
            int level = depth(t);
            while (counters.size() > level + 1) {
                counters.remove(counters.size() - 1);
            }
            while (counters.size() < level + 1) {
                counters.add(0);
            }
            counters.set(level, counters.get(level) + 1);
            StringBuilder outline = new StringBuilder();
            for (int c : counters) {
                outline.append(outline.isEmpty() ? "" : ".").append(c);
            }
            double fixedCost = Fields.number(t, "fixedCost");
            librelib.spec.ConstraintSpec constraint = Tracking.constraintOf(t);
            rows.add(new Snapshot.TaskRow(
                    t.getId(), text(t, KEY_FIELD), outline.toString(), text(t, "wbs"), level, t.getName(),
                    t.isWbsParent(), t.isMilestone(), Fields.bool(t, "estimated"),
                    Fields.text(t, "duration"), Times.format(t.getStart()), Times.format(t.getEnd()),
                    text(t, "predecessors"), byRow(text(t, "successors")), text(t, "notes"),
                    t instanceof NormalTask ? specForm(Fields.text(t, "taskType")) : null,
                    Fields.bool(t, "effortDriven"),
                    text(t, "work"), Fields.number(t, "cost"),
                    fixedCost == 0 ? null : fixedCost,
                    fixedCost == 0 ? null : specForm(Fields.text(t, "fixedCostAccrual")),
                    text(t, "resourceNames"),
                    t.isCritical(), text(t, "totalSlack"), text(t, "freeSlack"),
                    date(t, "earlyStart"), date(t, "earlyFinish"), date(t, "lateStart"), date(t, "lateFinish"),
                    constraint == null ? null : constraint.type(),
                    constraint == null || constraint.date() == null ? null : date(t, "constraintDate"),
                    date(t, "deadline"), progress(t), baseline(t)));
        }
        return rollUp(rows);
    }

    /**
     * Successors in row order ({@code 21;22FF}). ProjectLibre lists them in the order the links were made, which a
     * re-opened file no longer remembers; the predecessors keep the order they were typed in.
     */
    static String byRow(String successors) {
        if (successors == null || !successors.contains(";")) {
            return successors;
        }
        List<String> parts = new ArrayList<>(List.of(successors.split(";")));
        parts.sort(java.util.Comparator.comparingLong(p -> {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("^\\s*(\\d+)").matcher(p);
            return m.find() ? Long.parseLong(m.group(1)) : Long.MAX_VALUE;
        }));
        return String.join(";", parts);
    }

    static List<Snapshot.ResourceRow> resources(PodSession session) {
        List<Snapshot.ResourceRow> rows = new ArrayList<>();
        for (Resource r : session.resources()) {
            boolean material = !r.isLabor();
            rows.add(new Snapshot.ResourceRow(
                    r.getId(), text(r, KEY_FIELD), r.getName(), material ? "material" : "work",
                    text(r, "initials"), text(r, "group"), text(r, "emailAddress"), text(r, "materialLabel"),
                    material ? null : text(r, "maximumUnits"),
                    rate(Fields.text(r, "standardRate")),
                    material ? null : rate(Fields.text(r, "overtimeRate")),
                    Fields.number(r, "costPerUse"),
                    specForm(Fields.text(r, "accrueAt")),
                    r.getBaseCalendar() instanceof WorkingCalendar c ? c.getName() : null,
                    text(r, "work"), Fields.number(r, "cost"), text(r, "notes")));
        }
        return rows;
    }

    static List<Snapshot.AssignmentRow> assignments(PodSession session) {
        List<Snapshot.AssignmentRow> rows = new ArrayList<>();
        for (Task t : session.tasks()) {
            if (!(t instanceof NormalTask nt)) {
                continue;
            }
            for (Assignment a : Resources.assignments(nt)) {
                Resource r = a.getResource();
                rows.add(new Snapshot.AssignmentRow(
                        t.getId(), text(t, KEY_FIELD), t.getName(),
                        r.getId(), text(r, KEY_FIELD), r.getName(),
                        units(a, r), text(a, "work"), Fields.number(a, "cost"),
                        Times.format(a.getStart()), Times.format(a.getEnd())));
            }
        }
        return rows;
    }

    /** {@code 50%} for work resources; {@code 2} or {@code 2 компл.} for material ones. */
    private static String units(Assignment a, Resource r) {
        if (r.isLabor()) {
            return Fields.text(a, "assignmentUnits");
        }
        String label = emptyToNull(Fields.text(r, "materialLabel"));
        return Syntax.number(a.getUnits()) + (label == null ? "" : " " + label);
    }

    /** ProjectLibre's option text in spec form: {@code Fixed Units} → {@code fixed_units}. */
    static String specForm(String option) {
        String s = emptyToNull(option);
        return s == null ? null : s.strip().toLowerCase(java.util.Locale.ROOT).replace(' ', '_');
    }

    private static final Pattern RATE = Pattern.compile("[^0-9]*([0-9][0-9,]*(?:\\.[0-9]+)?)(?:/(\\w+))?.*");
    private static final Map<String, String> RATE_UNITS = Map.of(
            "minute", "min", "min", "min", "hour", "h", "day", "d", "week", "w", "month", "mo", "year", "y");

    /**
     * ProjectLibre's rate text in spec form: {@code $550.00/hour} → {@code 550/h}; {@code $120.00} → {@code 120}
     * (material: per unit). The currency symbol depends on the locale and is dropped.
     */
    public static String rate(String text) {
        String s = emptyToNull(text);
        if (s == null) {
            return null;
        }
        Matcher m = RATE.matcher(s.strip());
        if (!m.matches()) {
            return s;
        }
        String amount = Syntax.number(Double.parseDouble(m.group(1).replace(",", "")));
        if (m.group(2) == null) {
            return amount;
        }
        String unit = m.group(2).toLowerCase(java.util.Locale.ROOT).replaceAll("s$", "");
        return amount + "/" + RATE_UNITS.getOrDefault(unit, unit);
    }

    /** Base calendars used by the project, its tasks and its resources; the project calendar first. */
    static List<Snapshot.CalendarInfo> calendars(PodSession session) {
        Project p = session.project();
        Map<WorkingCalendar, List<String>> used = new LinkedHashMap<>();
        use(used, p.getWorkCalendar(), "project");
        for (Task t : session.tasks()) {
            if (t instanceof HasCalendar hc) {
                use(used, hc.getWorkCalendar(), "task " + t.getId());
            }
        }
        for (Object r : p.getResourcePool().getResourceList()) {
            if (r instanceof HasCalendar hc) {
                use(used, hc.getWorkCalendar(), "resource " + ((com.projectlibre1.pm.resource.Resource) r).getName());
            }
        }
        List<Snapshot.CalendarInfo> result = new ArrayList<>();
        for (Map.Entry<WorkingCalendar, List<String>> e : used.entrySet()) {
            WorkingCalendar cal = e.getKey();
            Snapshot.CalendarInfo info = new Snapshot.CalendarInfo(
                    cal.getName(), List.copyOf(e.getValue()), Calendars.week(cal), Calendars.exceptions(cal));
            // A file read from disk holds the project calendar and the resources' base calendar of the same name as
            // separate objects (ProjectLibre re-links resource calendars by name, D40). Identical ones are listed once;
            // different ones stay apart, because they schedule differently.
            int same = -1;
            for (int i = 0; i < result.size(); i++) {
                Snapshot.CalendarInfo r = result.get(i);
                if (r.name().equals(info.name()) && r.week().equals(info.week())
                        && r.exceptions().equals(info.exceptions())) {
                    same = i;
                }
            }
            if (same < 0) {
                result.add(info);
            } else {
                Snapshot.CalendarInfo r = result.get(same);
                List<String> users = new ArrayList<>(r.usedBy());
                users.addAll(info.usedBy());
                result.set(same, new Snapshot.CalendarInfo(r.name(), List.copyOf(users), r.week(), r.exceptions()));
            }
        }
        return result;
    }

    /** Records a use of the base calendar behind {@code c} (resource calendars are derived from a base). */
    private static void use(Map<WorkingCalendar, List<String>> used, WorkCalendar c, String user) {
        if (!(c instanceof WorkingCalendar wc)) {
            return;
        }
        WorkingCalendar base = wc.isBaseCalendar() ? wc : wc.getBaseCalendar() instanceof WorkingCalendar b ? b : null;
        if (base == null || !base.isBaseCalendar()) {
            return;
        }
        used.computeIfAbsent(base, k -> new ArrayList<>()).add(user);
    }

    static int depth(Task t) {
        int depth = 0;
        for (Task parent = t.getWbsParentTask(); parent != null; parent = parent.getWbsParentTask()) {
            depth++;
        }
        return depth;
    }

    // ---------------------------------------------------------------- tracking (M7)

    /** The task's progress, or null while it has none (0 %, no actual start). */
    private static Snapshot.Progress progress(Task t) {
        boolean summary = t.isWbsParent();
        double pc = summary ? summaryPercentComplete(t) : Fields.number(t, "percentComplete");
        String actualStart = date(t, "actualStart");
        if (pc <= 0 && actualStart == null) {
            return null;
        }
        boolean inProgress = pc > 0 && pc < 1 && !summary;
        String percent = Fields.text(t, "percentComplete").strip();
        String actualDuration = text(t, "actualDuration");
        String remainingDuration = text(t, "remainingDuration");
        if (summary) { // Task.getActualDuration / getRemainingDuration, with the GUI's % complete (D61)
            long duration = t.getDuration();
            long actual = Duration.useTimeUnitOfInNone(Math.round(pc * Duration.millis(duration)), duration);
            long remaining = Duration.useTimeUnitOfInNone(t.getDurationMillis() - Duration.millis(actual), actual);
            percent = Fields.field("percentComplete").toExternalText(pc, t).strip();
            actualDuration = Fields.field("actualDuration").toExternalText(new Duration(actual), t).strip();
            remainingDuration = Fields.field("remainingDuration").toExternalText(new Duration(remaining), t).strip();
        }
        return new Snapshot.Progress(percent, actualStart,
                pc >= 1 ? date(t, "actualFinish") : null,
                inProgress ? date(t, "stop") : null, inProgress ? date(t, "resume") : null,
                actualDuration, remainingDuration, text(t, "actualWork"),
                text(t, "remainingWork"), Fields.number(t, "actualCost"), Fields.number(t, "remainingCost"));
    }

    /**
     * A summary task's % complete as the GUI shows it (D61). ProjectLibre rolls it up as Σ(% complete × duration) /
     * Σ duration over the leaves of the project's task outline ({@code Task.getPercentComplete}). In the GUI that
     * outline holds every task's assignments as child nodes ({@code NodeModelFactory.createTaskModel}), so a task with
     * resources counts once per assignment, with the assignment's % complete and duration; a task without resources
     * (and a milestone) counts as itself. Headless, the outline has tasks only, which gives another number (53 % instead
     * of the GUI's 57 % for the Lab 5 phase), so librelib walks the GUI's leaves itself.
     */
    static double summaryPercentComplete(Task summary) {
        double numerator = 0;
        double denominator = 0;
        Project project = summary.getProject();
        Iterator<?> it = project.getTaskOutlineIterator();
        while (it.hasNext()) {
            if (!(it.next() instanceof NormalTask t) || t.isWbsParent() || !isUnder(t, summary)) {
                continue;
            }
            boolean assigned = false;
            for (Object o : t.getAssignments()) {
                Assignment a = (Assignment) o;
                if (a.isDefault()) {
                    continue;
                }
                assigned = true;
                double d = Duration.millis(a.getDuration());
                numerator += a.getPercentComplete() * d;
                denominator += d;
            }
            if (!assigned) {
                double d = Duration.millis(t.getDuration());
                numerator += t.getPercentComplete() * d;
                denominator += d;
            }
        }
        double value = denominator == 0 ? 0 : numerator / denominator;
        return value >= 0.9999 ? 1.0 : value; // Task.COMPLETE_THRESHOLD
    }

    private static boolean isUnder(Task t, Task summary) {
        for (Task p = t.getWbsParentTask(); p != null; p = p.getWbsParentTask()) {
            if (p == summary) {
                return true;
            }
        }
        return false;
    }

    /** The task's baseline, or null if none is saved for it. */
    private static Snapshot.Baseline baseline(Task t) {
        if (t.getSnapshot(Tracking.BASELINE) == null) {
            return null;
        }
        double cost = Fields.number(t, "baselineCost");
        return new Snapshot.Baseline(date(t, "baselineStart"), date(t, "baselineFinish"), text(t, "baselineDuration"),
                text(t, "baselineWork"), cost, text(t, "startOffset"), text(t, "finishOffset"),
                Fields.number(t, "cost") - cost);
    }

    /** "80 hours" → 80; null if the text is not in hours. */
    private static Double hours(String text) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(-?\\d+(?:\\.\\d+)?) hours?").matcher(text == null ? "" : text.strip());
        return m.matches() ? Double.valueOf(m.group(1)) : null;
    }

    private static String formatHours(double h) {
        return (h == Math.rint(h) ? String.valueOf((long) h) : String.valueOf(h)) + " hours";
    }

    /**
     * Summary rows get the sums of their leaf tasks' actual, remaining and baseline costs and baseline work: ProjectLibre
     * computes the costs for the GUI's table only (its fields read 0 for a summary task), and a summary's own baseline
     * work is a stale artifact (8 h, or the work of an earlier plan) that must not be shown as its work.
     */
    private static List<Snapshot.TaskRow> rollUp(List<Snapshot.TaskRow> rows) {
        List<Snapshot.TaskRow> result = new ArrayList<>(rows);
        for (int i = 0; i < rows.size(); i++) {
            Snapshot.TaskRow s = rows.get(i);
            if (!s.summary() || (s.progress() == null && s.baseline() == null)) {
                continue;
            }
            double actual = 0;
            double remaining = 0;
            double baseline = 0;
            double current = 0;
            double baselineWork = 0;
            boolean workSummable = true;
            for (int j = i + 1; j < rows.size() && rows.get(j).level() > s.level(); j++) {
                Snapshot.TaskRow leaf = rows.get(j);
                if (leaf.summary()) {
                    continue;
                }
                actual += leaf.progress() == null ? 0 : leaf.progress().actualCost();
                remaining += leaf.progress() == null ? leaf.cost() : leaf.progress().remainingCost();
                baseline += leaf.baseline() == null ? 0 : leaf.baseline().cost();
                current += leaf.cost();
                if (leaf.baseline() != null) {
                    Double hours = hours(leaf.baseline().work());
                    if (hours == null) {
                        workSummable = false;
                    } else {
                        baselineWork += hours;
                    }
                }
            }
            Snapshot.Progress p = s.progress() == null ? null : new Snapshot.Progress(s.progress().percentComplete(),
                    s.progress().actualStart(), s.progress().actualFinish(), null, null,
                    s.progress().actualDuration(), s.progress().remainingDuration(), s.progress().actualWork(),
                    s.progress().remainingWork(), actual, remaining);
            Snapshot.Baseline b = s.baseline() == null ? null : new Snapshot.Baseline(s.baseline().start(),
                    s.baseline().finish(), s.baseline().duration(),
                    workSummable ? formatHours(baselineWork) : s.baseline().work(), baseline,
                    s.baseline().startVariance(), s.baseline().finishVariance(), current - baseline);
            result.set(i, new Snapshot.TaskRow(s.id(), s.key(), s.outline(), s.wbs(), s.level(), s.name(), s.summary(),
                    s.milestone(), s.estimated(), s.duration(), s.start(), s.finish(), s.predecessors(),
                    s.successors(), s.notes(), s.type(), s.effortDriven(), s.work(), s.cost(), s.fixedCost(),
                    s.fixedCostAccrual(), s.resourceNames(), s.critical(), s.totalSlack(), s.freeSlack(),
                    s.earlyStart(), s.earlyFinish(), s.lateStart(), s.lateFinish(), s.constraint(),
                    s.constraintDate(), s.deadline(), p, b));
        }
        return result;
    }

    private static String statusDate(Project p) {
        Long d = Tracking.statusDate(p);
        return d == null ? null : Times.format(d);
    }

    private static String date(Object o, String field) {
        Long ms = Fields.date(o, field);
        return ms == null ? null : Times.format(ms);
    }

    private static String text(Object o, String field) {
        return emptyToNull(Fields.text(o, field));
    }

    private static String emptyToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
