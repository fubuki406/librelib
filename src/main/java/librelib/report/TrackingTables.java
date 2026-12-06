package librelib.report;

import librelib.report.SnapshotTables.Style;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lab 5 tables (M7): {@code show --costs} (the GUI's Cost table with the columns Lab 5 adds: cost, actual, remaining,
 * baseline, variance, work, % complete) and {@code show --tracking} (the Tracking and Variance tables: % complete,
 * actual dates, baseline against current dates, constraints and deadlines).
 */
public final class TrackingTables {

    private TrackingTables() {}

    /** Money of one row; a summary row and the project row hold the sums of their leaf tasks, as the GUI shows. */
    private record Costs(double cost, double actual, double remaining, Double baseline, Double hours) {

        static Costs of(Snapshot.TaskRow t) {
            double actual = t.progress() == null ? 0 : t.progress().actualCost();
            double remaining = t.progress() == null ? t.cost() : t.progress().remainingCost();
            return new Costs(t.cost(), actual, remaining, t.baseline() == null ? null : t.baseline().cost(),
                    hoursOf(t.work()));
        }

        Costs plus(Costs o) {
            return new Costs(cost + o.cost, actual + o.actual, remaining + o.remaining,
                    baseline == null && o.baseline == null ? null : nz(baseline) + nz(o.baseline),
                    hours == null || o.hours == null ? null : hours + o.hours);
        }

        static final Costs ZERO = new Costs(0, 0, 0, null, 0d);
    }

    /** Cost, actual, remaining, baseline and variance per task, summary rows with sums, and a project row. */
    public static Table costs(List<Snapshot.TaskRow> tasks, Style style) {
        List<Costs> costs = new ArrayList<>();
        Costs total = Costs.ZERO;
        for (int i = 0; i < tasks.size(); i++) {
            Snapshot.TaskRow t = tasks.get(i);
            if (!t.summary()) {
                Costs c = Costs.of(t);
                costs.add(c);
                total = total.plus(c);
                continue;
            }
            Costs sum = Costs.ZERO;
            for (int j = i + 1; j < tasks.size() && tasks.get(j).level() > t.level(); j++) {
                if (!tasks.get(j).summary()) {
                    sum = sum.plus(Costs.of(tasks.get(j)));
                }
            }
            costs.add(sum);
        }
        boolean csv = style == Style.CSV;
        List<List<String>> rows = new ArrayList<>();
        for (int i = 0; i < tasks.size(); i++) {
            Snapshot.TaskRow t = tasks.get(i);
            Costs c = costs.get(i);
            List<String> r = new ArrayList<>();
            r.add(String.valueOf(t.id()));
            if (csv) {
                r.add(nz(t.key()));
                r.add(t.name());
                r.add(String.valueOf(t.summary()));
            } else {
                r.add(name(t, style));
            }
            r.add(percent(t));
            addMoney(r, c);
            r.add(c.hours == null ? nz(t.work()) : SnapshotTables.number(c.hours) + " hours");
            rows.add(r);
        }
        List<String> last = new ArrayList<>();
        last.add("");
        if (csv) {
            last.addAll(List.of("", "Project", "true"));
        } else {
            last.add(style == Style.MARKDOWN ? "**Project**" : "Project");
        }
        last.add("");
        addMoney(last, total);
        last.add(total.hours == null ? "" : SnapshotTables.number(total.hours) + " hours");
        rows.add(last);
        List<String> headers = csv
                ? List.of("id", "key", "name", "summary", "percent_complete", "cost", "actual_cost", "remaining_cost",
                        "baseline_cost", "cost_variance", "work")
                : List.of("ID", "Name", "% Complete", "Cost", "Actual Cost", "Remaining Cost", "Baseline Cost",
                        "Variance", "Work");
        return new Table("Costs", headers, rows);
    }

    private static void addMoney(List<String> r, Costs c) {
        r.add(SnapshotTables.money(c.cost));
        r.add(SnapshotTables.money(c.actual));
        r.add(SnapshotTables.money(c.remaining));
        r.add(c.baseline == null ? "" : SnapshotTables.money(c.baseline));
        r.add(c.baseline == null ? "" : SnapshotTables.money(c.cost - c.baseline));
    }

    /** % complete, actual dates, baseline against current dates, constraint and deadline per task. */
    public static Table tracking(List<Snapshot.TaskRow> tasks, Style style) {
        boolean csv = style == Style.CSV;
        List<List<String>> rows = new ArrayList<>();
        for (Snapshot.TaskRow t : tasks) {
            Snapshot.Progress p = t.progress();
            Snapshot.Baseline b = t.baseline();
            List<String> r = new ArrayList<>();
            r.add(String.valueOf(t.id()));
            if (csv) {
                r.add(nz(t.key()));
                r.add(t.name());
                r.add(String.valueOf(t.summary()));
            } else {
                r.add(name(t, style));
            }
            r.add(percent(t));
            r.add(p == null ? "" : nz(p.actualStart()));
            r.add(p == null ? "" : nz(p.actualFinish()));
            if (csv) {
                r.add(p == null ? "" : nz(p.stop()));
                r.add(p == null ? "" : nz(p.resume()));
            }
            r.add(b == null ? "" : nz(b.start()));
            r.add(t.start());
            r.add(b == null ? "" : nz(b.startVariance()));
            r.add(b == null ? "" : nz(b.finish()));
            r.add(t.finish());
            r.add(b == null ? "" : nz(b.finishVariance()));
            if (csv) {
                r.add(nz(t.constraint()));
                r.add(nz(t.constraintDate()));
            } else {
                r.add(t.constraint() == null ? "" : t.constraint()
                        + (t.constraintDate() == null ? "" : " " + t.constraintDate()));
            }
            r.add(nz(t.deadline()));
            rows.add(r);
        }
        List<String> headers = csv
                ? List.of("id", "key", "name", "summary", "percent_complete", "actual_start", "actual_finish", "stop",
                        "resume", "baseline_start", "start", "start_variance", "baseline_finish", "finish",
                        "finish_variance", "constraint", "constraint_date", "deadline")
                : List.of("ID", "Name", "% Complete", "Actual Start", "Actual Finish", "Baseline Start", "Start",
                        "Start Var.", "Baseline Finish", "Finish", "Finish Var.", "Constraint", "Deadline");
        return new Table("Tracking", headers, rows);
    }

    private static String name(Snapshot.TaskRow t, Style style) {
        String name = style == Style.MARKDOWN && t.summary() ? "**" + t.name() + "**" : t.name();
        return "  ".repeat(t.level()) + name + (t.milestone() && style == Style.TEXT ? " ◆" : "");
    }

    private static String percent(Snapshot.TaskRow t) {
        return t.progress() == null ? "0%" : t.progress().percentComplete();
    }

    private static final Pattern HOURS = Pattern.compile("(-?\\d+(?:\\.\\d+)?) hours?");

    /** {@code 46 hours} → 46; null for another unit. */
    private static Double hoursOf(String work) {
        if (work == null) {
            return 0d;
        }
        Matcher m = HOURS.matcher(work.strip());
        return m.matches() ? Double.valueOf(m.group(1)) : null;
    }

    private static double nz(Double d) {
        return d == null ? 0 : d;
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
