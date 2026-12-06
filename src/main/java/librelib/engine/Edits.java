package librelib.engine;

import com.projectlibre1.pm.calendar.WorkingCalendar;
import com.projectlibre1.pm.resource.Resource;
import com.projectlibre1.pm.task.NormalTask;
import librelib.spec.CalendarExceptionSpec;
import librelib.spec.ResourceSpec;
import librelib.spec.SpecException;
import librelib.spec.Syntax;
import librelib.spec.TaskSpec;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Field setters shared by {@link Builder} (a new plan) and {@link Applier} (a change set): the same values reach
 * ProjectLibre the same way, through its field API (D5). A null value leaves the field alone; ProjectLibre rejecting a
 * value is a spec problem at {@code path}.
 */
final class Edits {

    private Edits() {}

    /** Key, WBS and notes (any task), then duration, estimated and milestone (leaf tasks). The name is set by caller. */
    static void taskFields(NormalTask task, TaskSpec t, boolean summary, String path) throws SpecException {
        set(task, Extractor.KEY_FIELD, t.key(), path + ".key");
        set(task, "wbs", t.wbs(), path + ".wbs");
        set(task, "notes", t.notes(), path + ".notes");
        Tracking.deadline(task, t.deadline(), path + ".deadline");
        if (summary) {
            return;
        }
        Syntax.Duration d = t.duration() == null ? null : parse(path + ".duration", () -> Syntax.duration(t.duration()));
        if (d == null && Boolean.TRUE.equals(t.milestone())) {
            d = new Syntax.Duration(0, Syntax.Unit.DAYS, false); // milestone: true alone = a 0-day milestone
        }
        if (d != null) {
            set(task, "duration", d.toProjectLibre(), path + ".duration");
        }
        if (t.estimated() != null) {
            set(task, "estimated", t.estimated().toString(), path + ".estimated");
        }
        if (Boolean.TRUE.equals(t.milestone()) && !d.isZero()) {
            set(task, "markTaskAsMilestone", "true", path + ".milestone");
        } else if (Boolean.FALSE.equals(t.milestone())) {
            set(task, "markTaskAsMilestone", "false", path + ".milestone");
        }
        Tracking.constraint(task, t.constraint(), path + ".constraint");
    }

    /** Task type, effort driven, fixed cost and its accrual (leaf tasks). */
    static void taskResourceFields(NormalTask task, TaskSpec t, String path) throws SpecException {
        if (t.type() != null) {
            set(task, "taskType", parse(path + ".type", () -> Syntax.taskType(t.type())), path + ".type");
        }
        if (t.effortDriven() != null) {
            set(task, "effortDriven", t.effortDriven().toString(), path + ".effort_driven");
        }
        if (t.fixedCost() != null) {
            set(task, "fixedCost", Syntax.number(t.fixedCost()), path + ".fixed_cost");
        }
        if (t.fixedCostAccrual() != null) {
            set(task, "fixedCostAccrual", parse(path + ".fixed_cost_accrual",
                    () -> Syntax.accrual(t.fixedCostAccrual())), path + ".fixed_cost_accrual");
        }
    }

    /**
     * The resource-sheet fields as typed into the GUI (the type first: it decides how rates are read). {@code material}
     * is the resource's type afterwards. The base calendar is set by the caller.
     */
    static void resourceFields(Resource res, ResourceSpec r, boolean material, String p) throws SpecException {
        set(res, Extractor.KEY_FIELD, r.key(), p + ".key");
        if (r.type() != null) {
            set(res, "resourceType", parse(p + ".type", () -> Syntax.resourceType(r.type())), p + ".type");
        }
        set(res, "initials", r.initials(), p + ".initials");
        set(res, "group", r.group(), p + ".group");
        set(res, "emailAddress", r.email(), p + ".email");
        set(res, "materialLabel", r.materialLabel(), p + ".material_label");
        if (r.maxUnits() != null) {
            set(res, "maximumUnits", Syntax.number(parse(p + ".max_units", () -> Syntax.percent(r.maxUnits())) * 100)
                    + "%", p + ".max_units");
        }
        if (r.standardRate() != null) {
            set(res, "standardRate", parse(p + ".standard_rate", () -> Syntax.rate(r.standardRate(), material))
                    .toProjectLibre(), p + ".standard_rate");
        }
        if (r.overtimeRate() != null) {
            set(res, "overtimeRate", parse(p + ".overtime_rate", () -> Syntax.rate(r.overtimeRate(), false))
                    .toProjectLibre(), p + ".overtime_rate");
        }
        if (r.costPerUse() != null) {
            set(res, "costPerUse", Syntax.number(r.costPerUse()), p + ".cost_per_use");
        }
        if (r.accrueAt() != null) {
            set(res, "accrueAt", parse(p + ".accrue_at", () -> Syntax.accrual(r.accrueAt())), p + ".accrue_at");
        }
        set(res, "notes", r.notes(), p + ".notes");
    }

    /** Week-day overrides, then dated exceptions ({@code reset: true} restores the week's hours). */
    static void editCalendar(WorkingCalendar cal, Map<String, List<String>> week, List<CalendarExceptionSpec> exceptions,
                             String path) throws SpecException {
        // working days first, so that a week never passes through "no working day at all"
        for (boolean working : new boolean[] {true, false}) {
            for (Map.Entry<String, List<String>> e : week.entrySet()) {
                List<String> hours = e.getValue() == null ? List.of() : e.getValue();
                if (Syntax.isOff(hours) == working) {
                    continue;
                }
                String p = path + ".week." + e.getKey();
                try {
                    Calendars.setWeekDays(cal, Syntax.days(e.getKey()), working ? Syntax.hours(hours) : null);
                } catch (Syntax.SyntaxException | EngineException ex) {
                    throw new SpecException(p, ex.getMessage());
                }
            }
        }
        for (int i = 0; i < exceptions.size(); i++) {
            CalendarExceptionSpec x = exceptions.get(i);
            String p = path + ".exceptions[" + i + "]";
            try {
                LocalDate from = Syntax.date(x.date());
                LocalDate to = x.to() == null ? from : Syntax.date(x.to());
                if (Boolean.TRUE.equals(x.reset())) {
                    Calendars.resetDays(cal, from, to);
                    continue;
                }
                boolean off = Boolean.FALSE.equals(x.working()) || x.hours() == null || Syntax.isOff(x.hours());
                Calendars.setDays(cal, from, to, off ? null : Syntax.hours(x.hours()));
            } catch (Syntax.SyntaxException | EngineException ex) {
                throw new SpecException(p, ex.getMessage());
            }
        }
    }

    /** Sets a field; null leaves it alone. ProjectLibre rejecting the value is a spec problem. */
    static void set(Object target, String field, String value, String path) throws SpecException {
        if (value == null) {
            return;
        }
        try {
            Fields.set(target, field, value);
        } catch (EngineException e) {
            throw new SpecException(path, "ProjectLibre rejected the value: " + e.getMessage());
        }
    }

    interface Parser<T> {
        T parse() throws Syntax.SyntaxException;
    }

    static <T> T parse(String path, Parser<T> p) throws SpecException {
        try {
            return p.parse();
        } catch (Syntax.SyntaxException e) {
            throw new SpecException(path, e.getMessage());
        }
    }
}
