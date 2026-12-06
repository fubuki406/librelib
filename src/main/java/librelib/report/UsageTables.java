package librelib.report;

import librelib.report.SnapshotTables.Style;

import java.util.ArrayList;
import java.util.List;

/**
 * Lab 4 tables for {@code show --usage}, {@code --task-usage} and {@code --critical}: Resource Usage, Task Usage,
 * over-allocations and the critical path with slack (docs/architecture.md §8).
 */
public final class UsageTables {

    /** Marks a period in which a resource has more work than it can do (text and Markdown). */
    public static final String OVER_MARK = "!";

    private UsageTables() {}

    /**
     * Resource Usage: a row per work resource (total, peak load, hours per period) and under it a row per assignment.
     * Periods with more work than available are marked with {@value #OVER_MARK}.
     */
    public static Table resourceUsage(Usage u, Style style) {
        List<List<String>> rows = new ArrayList<>();
        for (Usage.ResourceUsage r : u.resources()) {
            if (style == Style.CSV) {
                rows.add(csvRow("resource", r.id(), r.key(), r.name(), null, null, null, r.total(), r.work()));
                rows.add(csvRow("available", r.id(), r.key(), r.name(), null, null, null,
                        sum(r.available()), r.available()));
                for (Usage.Line a : r.assignments()) {
                    rows.add(csvRow("assignment", r.id(), r.key(), r.name(), a.id(), a.key(), a.name(), a.total(),
                            a.work()));
                }
                continue;
            }
            List<String> row = new ArrayList<>(List.of(String.valueOf(r.id()), r.name(), hours(r.total()),
                    r.peak() == null ? "" : r.peak() + (r.overallocated() ? " " + OVER_MARK : "")));
            for (int i = 0; i < u.periods().size(); i++) {
                double w = r.work().get(i);
                row.add(cell(w) + (w > r.available().get(i) + 0.01 ? OVER_MARK : ""));
            }
            rows.add(row);
            for (Usage.Line a : r.assignments()) {
                List<String> line = new ArrayList<>(List.of("", "↳ " + a.id() + " " + a.name(), hours(a.total()), ""));
                for (double w : a.work()) {
                    line.add(cell(w));
                }
                rows.add(line);
            }
        }
        if (style == Style.CSV) {
            return new Table("Resource usage", csvHeaders(u, "resource"), rows);
        }
        List<String> headers = new ArrayList<>(List.of("ID", "Resource / task", "Work, h", "Peak"));
        headers.addAll(labels(u));
        return new Table("Resource usage (hours per " + u.by() + "; " + OVER_MARK + " = more work than available)",
                headers, rows);
    }

    /** Task Usage: a row per task (summary rows sum their sub-tasks) and under it a row per work resource. */
    public static Table taskUsage(Usage u, Style style) {
        List<List<String>> rows = new ArrayList<>();
        for (Usage.TaskUsage t : u.tasks()) {
            if (style == Style.CSV) {
                rows.add(csvRow("task", t.id(), t.key(), t.name(), null, null, null, t.total(), t.work()));
                for (Usage.Line a : t.assignments()) {
                    rows.add(csvRow("assignment", t.id(), t.key(), t.name(), a.id(), a.key(), a.name(), a.total(),
                            a.work()));
                }
                continue;
            }
            List<String> row = new ArrayList<>(List.of(String.valueOf(t.id()), "  ".repeat(t.level()) + t.name(),
                    hours(t.total())));
            for (double w : t.work()) {
                row.add(cell(w));
            }
            rows.add(row);
            for (Usage.Line a : t.assignments()) {
                List<String> line = new ArrayList<>(List.of("", "  ".repeat(t.level()) + "↳ " + a.name(),
                        hours(a.total())));
                for (double w : a.work()) {
                    line.add(cell(w));
                }
                rows.add(line);
            }
        }
        if (style == Style.CSV) {
            return new Table("Task usage", csvHeaders(u, "task"), rows);
        }
        List<String> headers = new ArrayList<>(List.of("ID", "Task / resource", "Work, h"));
        headers.addAll(labels(u));
        return new Table("Task usage (hours per " + u.by() + ")", headers, rows);
    }

    /** One row per over-allocation period; an empty table says there is none. */
    public static Table overallocations(Usage u, Style style) {
        List<List<String>> rows = new ArrayList<>();
        for (Usage.Overallocation o : u.overallocations()) {
            List<String> tasks = new ArrayList<>();
            for (int i = 0; i < o.taskIds().size(); i++) {
                tasks.add(style == Style.CSV ? String.valueOf(o.taskIds().get(i))
                        : o.taskIds().get(i) + " " + o.tasks().get(i));
            }
            rows.add(List.of(String.valueOf(o.resourceId()), o.resource(), o.from(), o.to(), String.valueOf(o.days()),
                    o.peak(), o.maxUnits(), hours(o.work()), hours(o.available()),
                    String.join(style == Style.CSV ? ";" : ", ", tasks)));
        }
        List<String> headers = style == Style.CSV
                ? List.of("resource_id", "resource", "from", "to", "days", "peak", "max_units", "work", "available",
                "task_ids")
                : List.of("ID", "Resource", "From", "To", "Days", "Peak", "Max units", "Work, h", "Available, h",
                "Tasks");
        return new Table(rows.isEmpty() && style != Style.CSV ? "Over-allocations: none" : "Over-allocations",
                headers, rows);
    }

    /** The critical path view: dates, early/late window, slack and the critical flag of every task. */
    public static Table critical(List<Snapshot.TaskRow> tasks, Style style) {
        List<List<String>> rows = new ArrayList<>();
        for (Snapshot.TaskRow t : tasks) {
            String name = style == Style.CSV ? t.name() : "  ".repeat(t.level()) + t.name();
            rows.add(List.of(String.valueOf(t.id()), name, t.duration(), t.start(), t.finish(), nz(t.earlyStart()),
                    nz(t.earlyFinish()), nz(t.lateStart()), nz(t.lateFinish()), nz(t.freeSlack()), nz(t.totalSlack()),
                    style == Style.CSV ? String.valueOf(t.critical()) : t.critical() ? "yes" : ""));
        }
        List<String> headers = style == Style.CSV
                ? List.of("id", "name", "duration", "start", "finish", "early_start", "early_finish", "late_start",
                "late_finish", "free_slack", "total_slack", "critical")
                : List.of("ID", "Name", "Duration", "Start", "Finish", "Early start", "Early finish", "Late start",
                "Late finish", "Free slack", "Total slack", "Critical");
        return new Table("Critical path and slack", headers, rows);
    }

    /** Which tasks are critical, which have slack, which have negative slack (leaf tasks and milestones). */
    public static Table criticalSummary(List<Snapshot.TaskRow> tasks) {
        List<Long> critical = new ArrayList<>();
        List<String> slack = new ArrayList<>();
        List<String> negative = new ArrayList<>();
        for (Snapshot.TaskRow t : tasks) {
            if (t.summary()) {
                continue;
            }
            if (isNegative(t.totalSlack())) {
                negative.add(t.id() + " (" + t.totalSlack() + ")");
            } else if (t.critical()) {
                critical.add(t.id());
            } else {
                slack.add(t.id() + " (" + nz(t.totalSlack()) + ")");
            }
        }
        List<List<String>> rows = List.of(
                List.of("Critical tasks", critical.isEmpty() ? "none" : ranges(critical)),
                List.of("Tasks with slack (total)", slack.isEmpty() ? "none" : String.join(", ", slack)),
                List.of("Negative slack", negative.isEmpty() ? "none" : String.join(", ", negative)));
        return new Table("Critical path", List.of("", "Tasks (row IDs)"), rows);
    }

    /** True for ProjectLibre slack text below zero ({@code -2 days}). */
    public static boolean isNegative(String slack) {
        return slack != null && slack.strip().startsWith("-");
    }

    /** {@code 1, 2, 3, 5, 7, 8} → {@code 1-3, 5, 7-8}. */
    static String ranges(List<Long> ids) {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < ids.size()) {
            int j = i;
            while (j + 1 < ids.size() && ids.get(j + 1) == ids.get(j) + 1) {
                j++;
            }
            if (!sb.isEmpty()) {
                sb.append(", ");
            }
            sb.append(ids.get(i));
            if (j > i) {
                sb.append('-').append(ids.get(j));
            }
            i = j + 1;
        }
        return sb.toString();
    }

    private static List<String> csvHeaders(Usage u, String owner) {
        List<String> headers = new ArrayList<>(List.of("row", owner + "_id", owner + "_key", owner,
                "task".equals(owner) ? "resource_id" : "task_id", "task".equals(owner) ? "resource_key" : "task_key",
                "task".equals(owner) ? "resource" : "task", "total"));
        headers.addAll(u.periods());
        return headers;
    }

    private static List<String> csvRow(String kind, long id, String key, String name, Long otherId, String otherKey,
                                       String other, double total, List<Double> values) {
        List<String> row = new ArrayList<>(List.of(kind, String.valueOf(id), nz(key), name,
                otherId == null ? "" : String.valueOf(otherId), nz(otherKey), nz(other), number(total)));
        for (double v : values) {
            row.add(number(v));
        }
        return row;
    }

    /** Short period labels: {@code 2026-10-05} (day, week) or {@code 2026-10} (month). */
    private static List<String> labels(Usage u) {
        return u.periods().stream().map(p -> "month".equals(u.by()) ? p.substring(0, 7) : p).toList();
    }

    private static double sum(List<Double> values) {
        double s = 0;
        for (double v : values) {
            s += v;
        }
        return Overallocations.round(s);
    }

    /** Hours in a table cell; blank for none, as in ProjectLibre's usage views. */
    private static String cell(double hours) {
        return hours == 0 ? "" : number(hours);
    }

    private static String hours(double hours) {
        return number(hours);
    }

    static String number(double v) {
        double r = Overallocations.round(v);
        return r == Math.rint(r) ? String.valueOf((long) r) : String.valueOf(r);
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
