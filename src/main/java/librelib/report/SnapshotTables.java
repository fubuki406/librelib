package librelib.report;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Turns snapshot sections into {@link Table}s for {@code show --format table|md|csv}. */
public final class SnapshotTables {

    private SnapshotTables() {}

    /** How the table will be printed: CSV gets every column and no decoration. */
    public enum Style { TEXT, MARKDOWN, CSV }

    public static Table project(Snapshot.ProjectInfo p) {
        List<List<String>> rows = new ArrayList<>();
        rows.add(List.of("Name", p.name()));
        rows.add(List.of("Manager", nz(p.manager())));
        rows.add(List.of("Start", p.start()));
        rows.add(List.of("Finish", p.finish()));
        rows.add(List.of("Calendar", nz(p.calendar())));
        rows.add(List.of("Hours per day", number(p.hoursPerDay())));
        rows.add(List.of("Hours per week", number(p.hoursPerWeek())));
        rows.add(List.of("Days per month", number(p.daysPerMonth())));
        rows.add(List.of("Tasks", String.valueOf(p.taskCount())));
        rows.add(List.of("Resources", String.valueOf(p.resourceCount())));
        if (p.statusDate() != null) {
            rows.add(List.of("Status date", p.statusDate()));
        }
        rows.add(List.of("Notes", nz(p.notes())));
        return new Table("Project", List.of("Field", "Value"), rows);
    }

    /** Laid out like Project &gt; Statistics in the GUI. */
    public static Table statistics(Snapshot.Statistics s) {
        List<List<String>> rows = new ArrayList<>();
        rows.add(List.of("Start", nz(s.start()), nz(s.baselineStart()), nz(s.actualStart()), ""));
        rows.add(List.of("Finish", nz(s.finish()), nz(s.baselineFinish()), nz(s.actualFinish()), ""));
        rows.add(List.of("Duration", nz(s.duration()), nz(s.baselineDuration()), nz(s.actualDuration()),
                nz(s.remainingDuration())));
        rows.add(List.of("Work", nz(s.work()), nz(s.baselineWork()), nz(s.actualWork()), nz(s.remainingWork())));
        rows.add(List.of("Cost", money(s.cost()), money(s.baselineCost()), money(s.actualCost()),
                money(s.remainingCost())));
        return new Table("Statistics", List.of("", "Current", "Baseline", "Actual", "Remaining"), rows);
    }

    public static Table tasks(List<Snapshot.TaskRow> tasks, Style style) {
        if (style == Style.CSV) {
            List<List<String>> rows = new ArrayList<>();
            for (Snapshot.TaskRow t : tasks) {
                rows.add(List.of(String.valueOf(t.id()), nz(t.key()), t.outline(), nz(t.wbs()),
                        String.valueOf(t.level()), t.name(), String.valueOf(t.summary()), String.valueOf(t.milestone()),
                        String.valueOf(t.estimated()), t.duration(), t.start(), t.finish(), nz(t.predecessors()),
                        nz(t.successors()), nz(t.notes()), nz(t.type()), String.valueOf(t.effortDriven()),
                        nz(t.work()), money(t.cost()), t.fixedCost() == null ? "" : money(t.fixedCost()),
                        nz(t.fixedCostAccrual()), nz(t.resourceNames()), String.valueOf(t.critical()),
                        nz(t.totalSlack()), nz(t.freeSlack()), nz(t.earlyStart()), nz(t.earlyFinish()),
                        nz(t.lateStart()), nz(t.lateFinish())));
            }
            return new Table("Tasks", List.of("id", "key", "outline", "wbs", "level", "name", "summary", "milestone",
                    "estimated", "duration", "start", "finish", "predecessors", "successors", "notes", "type",
                    "effort_driven", "work", "cost", "fixed_cost", "fixed_cost_accrual", "resource_names", "critical",
                    "total_slack", "free_slack", "early_start", "early_finish", "late_start", "late_finish"), rows);
        }
        boolean wbs = tasks.stream().anyMatch(t -> t.wbs() != null);
        boolean keys = tasks.stream().anyMatch(t -> t.key() != null);
        // resources, work and cost only once the plan has them (Lab 3 on), so Lab 1/2 tables stay narrow
        boolean costs = tasks.stream().anyMatch(t -> t.resourceNames() != null || t.cost() != 0);
        List<String> headers = new ArrayList<>(List.of("ID"));
        if (wbs) {
            headers.add("WBS");
        }
        headers.addAll(List.of("Name", "Duration", "Start", "Finish", "Predecessors", "Successors"));
        if (costs) {
            headers.addAll(List.of("Resources", "Work", "Cost"));
        }
        if (keys) {
            headers.add("Key");
        }
        List<List<String>> rows = new ArrayList<>();
        for (Snapshot.TaskRow t : tasks) {
            List<String> r = new ArrayList<>(List.of(String.valueOf(t.id())));
            if (wbs) {
                r.add(nz(t.wbs()));
            }
            String indent = style == Style.MARKDOWN ? "  ".repeat(t.level()) : "  ".repeat(t.level());
            String name = style == Style.MARKDOWN && t.summary() ? "**" + t.name() + "**" : t.name();
            r.add(indent + name + (t.milestone() && style == Style.TEXT ? " ◆" : ""));
            r.addAll(List.of(t.duration(), t.start(), t.finish(), nz(t.predecessors()), nz(t.successors())));
            if (costs) {
                r.addAll(List.of(nz(t.resourceNames()), nz(t.work()), money(t.cost())));
            }
            if (keys) {
                r.add(nz(t.key()));
            }
            rows.add(r);
        }
        return new Table("Tasks", headers, rows);
    }

    /** The resource sheet, with the columns of the GUI's Resource Sheet, plus work and cost. */
    public static Table resources(List<Snapshot.ResourceRow> resources, Style style) {
        List<List<String>> rows = new ArrayList<>();
        if (style == Style.CSV) {
            for (Snapshot.ResourceRow r : resources) {
                rows.add(List.of(String.valueOf(r.id()), nz(r.key()), r.name(), r.type(), nz(r.initials()),
                        nz(r.group()), nz(r.email()), nz(r.materialLabel()), nz(r.maxUnits()), nz(r.standardRate()),
                        nz(r.overtimeRate()), money(r.costPerUse()), nz(r.accrueAt()), nz(r.calendar()), nz(r.work()),
                        money(r.cost()), nz(r.notes())));
            }
            return new Table("Resources", List.of("id", "key", "name", "type", "initials", "group", "email",
                    "material_label", "max_units", "standard_rate", "overtime_rate", "cost_per_use", "accrue_at",
                    "calendar", "work", "cost", "notes"), rows);
        }
        boolean keys = resources.stream().anyMatch(r -> r.key() != null);
        boolean groups = resources.stream().anyMatch(r -> r.group() != null);
        boolean labels = resources.stream().anyMatch(r -> r.materialLabel() != null);
        List<String> headers = new ArrayList<>(List.of("ID", "Name", "Type"));
        if (labels) {
            headers.add("Material Label");
        }
        headers.add("Initials");
        if (groups) {
            headers.add("Group");
        }
        headers.addAll(List.of("Max Units", "Std. Rate", "Ovt. Rate", "Cost/Use", "Accrue At", "Base Calendar",
                "Work", "Cost"));
        if (keys) {
            headers.add("Key");
        }
        for (Snapshot.ResourceRow r : resources) {
            List<String> row = new ArrayList<>(List.of(String.valueOf(r.id()), r.name(), r.type()));
            if (labels) {
                row.add(nz(r.materialLabel()));
            }
            row.add(nz(r.initials()));
            if (groups) {
                row.add(nz(r.group()));
            }
            row.addAll(List.of(nz(r.maxUnits()), nz(r.standardRate()), nz(r.overtimeRate()), money(r.costPerUse()),
                    nz(r.accrueAt()), nz(r.calendar()), nz(r.work()), money(r.cost())));
            if (keys) {
                row.add(nz(r.key()));
            }
            rows.add(row);
        }
        return new Table("Resources", headers, rows);
    }

    /** Assignments in task order (Task Usage without the time-phased part). */
    public static Table assignments(List<Snapshot.AssignmentRow> assignments, Style style) {
        List<List<String>> rows = new ArrayList<>();
        if (style == Style.CSV) {
            for (Snapshot.AssignmentRow a : assignments) {
                rows.add(List.of(String.valueOf(a.taskId()), nz(a.taskKey()), a.task(), String.valueOf(a.resourceId()),
                        nz(a.resourceKey()), a.resource(), a.units(), nz(a.work()), money(a.cost()), a.start(),
                        a.finish()));
            }
            return new Table("Assignments", List.of("task_id", "task_key", "task", "resource_id", "resource_key",
                    "resource", "units", "work", "cost", "start", "finish"), rows);
        }
        for (Snapshot.AssignmentRow a : assignments) {
            rows.add(List.of(String.valueOf(a.taskId()), a.task(), a.resource(), a.units(), nz(a.work()),
                    money(a.cost()), a.start(), a.finish()));
        }
        return new Table("Assignments", List.of("Task ID", "Task", "Resource", "Units", "Work", "Cost", "Start",
                "Finish"), rows);
    }

    /** One table per calendar (week and exceptions), or one long table for CSV. */
    public static List<Table> calendars(List<Snapshot.CalendarInfo> calendars, Style style) {
        List<Table> tables = new ArrayList<>();
        if (style == Style.CSV) {
            List<List<String>> rows = new ArrayList<>();
            for (Snapshot.CalendarInfo c : calendars) {
                for (Map.Entry<String, List<String>> d : c.week().entrySet()) {
                    rows.add(List.of(c.name(), String.join(";", c.usedBy()), "week", d.getKey(), "",
                            String.valueOf(!d.getValue().isEmpty()), String.join(";", d.getValue()), ""));
                }
                for (Snapshot.CalendarException x : c.exceptions()) {
                    rows.add(List.of(c.name(), String.join(";", c.usedBy()), "exception", x.date(), nz(x.to()),
                            String.valueOf(x.working()), String.join(";", x.hours()),
                            String.valueOf(Boolean.TRUE.equals(x.artifact()))));
                }
            }
            tables.add(new Table("Calendars", List.of("calendar", "used_by", "kind", "day_or_date", "to", "working",
                    "hours", "artifact"), rows));
            return tables;
        }
        for (Snapshot.CalendarInfo c : calendars) {
            List<List<String>> rows = new ArrayList<>();
            for (Map.Entry<String, List<String>> d : c.week().entrySet()) {
                rows.add(List.of(d.getKey(), hours(d.getValue())));
            }
            for (Snapshot.CalendarException x : c.exceptions()) {
                String when = x.date() + (x.to() == null ? "" : " … " + x.to());
                rows.add(List.of(when, (x.working() ? hours(x.hours()) : "non-working")
                        + (Boolean.TRUE.equals(x.artifact()) ? "  (artifact: not at midnight)" : "")));
            }
            tables.add(new Table("Calendar \"" + c.name() + "\" (used by " + String.join(", ", c.usedBy()) + ")",
                    List.of("Day", "Working hours"), rows));
        }
        return tables;
    }

    private static String hours(List<String> ranges) {
        return ranges.isEmpty() ? "non-working" : String.join(", ", ranges);
    }

    static String number(double d) {
        if (d == Math.rint(d)) {
            return String.valueOf((long) d);
        }
        return String.format(Locale.ROOT, "%.2f", d);
    }

    static String money(double d) {
        return String.format(Locale.ROOT, "%.2f", d);
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
