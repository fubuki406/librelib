package librelib.report;

import librelib.report.SnapshotTables.Style;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Periods, over-allocation periods, usage tables and the Lab 4 check rules, without ProjectLibre. */
class UsageTest {

    @Test
    void periods() {
        LocalDate wed = LocalDate.of(2026, 10, 7);
        assertThat(Period.day.start(wed)).isEqualTo(wed);
        assertThat(Period.week.start(wed)).isEqualTo(LocalDate.of(2026, 10, 5));
        assertThat(Period.week.start(LocalDate.of(2026, 10, 11))).isEqualTo(LocalDate.of(2026, 10, 5)); // Sunday
        assertThat(Period.month.start(wed)).isEqualTo(LocalDate.of(2026, 10, 1));
        assertThat(Period.week.starts(wed, LocalDate.of(2026, 10, 19)))
                .containsExactly(LocalDate.of(2026, 10, 5), LocalDate.of(2026, 10, 12), LocalDate.of(2026, 10, 19));
        assertThat(Period.month.starts(LocalDate.of(2026, 10, 6), LocalDate.of(2026, 12, 21))).hasSize(3);
        assertThat(Period.auto(wed, wed.plusDays(Period.AUTO_DAYS - 1))).isEqualTo(Period.day);
        assertThat(Period.auto(wed, wed.plusDays(Period.AUTO_DAYS))).isEqualTo(Period.week);
        assertThat(Period.auto(wed, wed.plusYears(3))).isEqualTo(Period.month);
        assertThat(Period.parse(" Weeks")).isEqualTo(Period.week);
        assertThatThrownBy(() -> Period.parse("year")).hasMessageContaining("use day, week or month");
    }

    private static Usage.DayLoad day(String date, double work, double available, double peak, long... tasks) {
        List<Long> ids = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (long t : tasks) {
            ids.add(t);
            names.add("T" + t);
        }
        return new Usage.DayLoad(date, work, available, peak, peak > 1 + 1e-6 || work > available, ids, names);
    }

    @Test
    void overallocatedDaysBecomePeriods() {
        List<Usage.DayLoad> days = List.of(
                day("2026-11-12", 8, 8, 1, 13),
                day("2026-11-13", 9, 8, 2, 13, 14),
                day("2026-11-14", 0, 0, 0),             // weekend: does not break the run
                day("2026-11-15", 0, 0, 0),
                day("2026-11-16", 16, 8, 2, 13, 14),
                day("2026-11-17", 8, 8, 1, 14),          // a normal working day ends it
                day("2026-11-18", 12, 8, 1.5, 15));
        List<Usage.Overallocation> periods = Overallocations.merge(4, "ioteng", "Інженер IoT", "100%", days);
        assertThat(periods).hasSize(2);
        Usage.Overallocation first = periods.get(0);
        assertThat(first.from()).isEqualTo("2026-11-13");
        assertThat(first.to()).isEqualTo("2026-11-16");
        assertThat(first.days()).isEqualTo(2);
        assertThat(first.peak()).isEqualTo("200%");
        assertThat(first.work()).isEqualTo(25);
        assertThat(first.available()).isEqualTo(16);
        assertThat(first.taskIds()).containsExactly(13L, 14L);
        assertThat(periods.get(1).from()).isEqualTo("2026-11-18");
        assertThat(periods.get(1).peak()).isEqualTo("150%");
        assertThat(Overallocations.merge(1, null, "x", "100%", days.subList(0, 1))).isEmpty();
        assertThat(Overallocations.percent(1.375)).isEqualTo("137.5%");
        assertThat(Overallocations.round(1 / 3d)).isEqualTo(0.33);
    }

    /** Two weeks, one resource on two tasks, over-allocated in the second week. */
    static Usage sample() {
        Usage.ResourceUsage r = new Usage.ResourceUsage(4, "ioteng", "Інженер IoT", "100%", 90,
                List.of(30d, 60d), List.of(40d, 40d), "200%", true, List.of(
                new Usage.Line(13, "points", "Точки", 50, List.of(30d, 20d)),
                new Usage.Line(14, "gateway", "Шлюз", 40, List.of(0d, 40d))));
        Usage.TaskUsage phase = new Usage.TaskUsage(12, null, "Етап", 0, true, 90, List.of(30d, 60d), List.of());
        Usage.TaskUsage points = new Usage.TaskUsage(13, "points", "Точки", 1, false, 50, List.of(30d, 20d),
                List.of(new Usage.Line(4, "ioteng", "Інженер IoT", 50, List.of(30d, 20d))));
        Usage.Overallocation o = new Usage.Overallocation(4, "ioteng", "Інженер IoT", "2026-11-13", "2026-11-24", 8,
                "200%", "100%", 119, 64, List.of(13L, 14L), List.of("Точки", "Шлюз"));
        return new Usage("week", List.of("2026-11-09", "2026-11-16"), List.of(r), List.of(phase, points),
                List.of(o));
    }

    @Test
    void resourceUsageTable() {
        Usage u = sample();
        String text = UsageTables.resourceUsage(u, Style.TEXT).text();
        assertThat(text).contains("Resource usage (hours per week; ! = more work than available)",
                "Інженер IoT", "200% !", "60!", "↳ 14 Шлюз");
        assertThat(text).doesNotContain("30!");
        String csv = UsageTables.resourceUsage(u, Style.CSV).csv();
        assertThat(csv).startsWith("row,resource_id,resource_key,resource,task_id,task_key,task,total,2026-11-09,"
                + "2026-11-16\r\n");
        assertThat(csv).contains("resource,4,ioteng,Інженер IoT,,,,90,30,60", "available,4,ioteng,Інженер IoT,,,,80,40,40",
                "assignment,4,ioteng,Інженер IoT,14,gateway,Шлюз,40,0,40");
    }

    @Test
    void taskUsageAndOverallocationTables() {
        Usage u = sample();
        String text = UsageTables.taskUsage(u, Style.MARKDOWN).markdown();
        assertThat(text).contains("### Task usage (hours per week)", "| 12 | Етап | 90 | 30 | 60 |",
                "↳ Інженер IoT | 50 | 30 | 20 |");
        String over = UsageTables.overallocations(u, Style.TEXT).text();
        assertThat(over).contains("Over-allocations", "2026-11-13", "2026-11-24", "119", "64", "13 Точки, 14 Шлюз");
        Usage none = new Usage("week", u.periods(), u.resources(), null, List.of());
        assertThat(UsageTables.overallocations(none, Style.TEXT).text()).startsWith("Over-allocations: none");
    }

    @Test
    void aWindowKeepsTotals() {
        Usage w = sample().window(1, 2);
        assertThat(w.periods()).containsExactly("2026-11-16");
        assertThat(w.resources().get(0).work()).containsExactly(60d);
        assertThat(w.resources().get(0).total()).isEqualTo(90);
        assertThat(w.resources().get(0).assignments().get(1).work()).containsExactly(40d);
        assertThat(w.tasks().get(1).assignments().get(0).work()).containsExactly(20d);
        assertThat(w.overallocations()).hasSize(1);
    }

    private static Snapshot.TaskRow task(long id, String name, boolean summary, boolean critical, String total,
                                         String free) {
        return new Snapshot.TaskRow(id, null, String.valueOf(id), null, summary ? 0 : 1, name, summary, false, false,
                "1 day", "2026-11-02 08:00", "2026-11-02 17:00", null, null, null, "fixed_units", true, "8 hours", 0,
                null, null, null, critical, total, free, "2026-11-02 08:00", "2026-11-02 17:00", "2026-11-02 08:00",
                "2026-11-02 17:00");
    }

    @Test
    void criticalPathTables() {
        List<Snapshot.TaskRow> rows = List.of(
                task(1, "Етап", true, true, "0 days", "0 days"),
                task(2, "A", false, true, "0 days", "0 days"),
                task(3, "B", false, true, "0 days", "0 days"),
                task(4, "C", false, false, "4 days", "2 days"),
                task(5, "D", false, true, "-2 days", "0 days"),
                task(6, "E", false, true, "0 days", "0 days"));
        String summary = UsageTables.criticalSummary(rows).text();
        assertThat(summary).contains("Critical tasks", "2-3, 6", "4 (4 days)", "5 (-2 days)");
        String table = UsageTables.critical(rows, Style.CSV).csv();
        assertThat(table).startsWith("id,name,duration,start,finish,early_start,early_finish,late_start,late_finish,"
                + "free_slack,total_slack,critical\r\n");
        assertThat(table).contains("4,C,1 day,2026-11-02 08:00,2026-11-02 17:00,2026-11-02 08:00,2026-11-02 17:00,"
                + "2026-11-02 08:00,2026-11-02 17:00,2 days,4 days,false");
        assertThat(UsageTables.isNegative(" -0.5 days")).isTrue();
        assertThat(UsageTables.isNegative("0 days")).isFalse();
        assertThat(UsageTables.isNegative(null)).isFalse();
        assertThat(UsageTables.ranges(List.of(1L, 2L, 3L, 5L, 7L, 8L))).isEqualTo("1-3, 5, 7-8");
    }

    @Test
    void checkReportsNegativeSlackAndOverallocations() {
        List<Snapshot.TaskRow> rows = List.of(
                task(1, "Етап", true, true, "-2 days", "0 days"),     // summary rows are not reported
                task(2, "A", false, true, "-2 days", "0 days"),
                task(3, "B", false, false, "3 days", "3 days"));
        Snapshot s = new Snapshot(null, null, rows, null, null, null, sample());
        Checks.Report r = Checks.run(s);
        assertThat(r.findings()).filteredOn(f -> f.rule().equals("negative-slack"))
                .singleElement().satisfies(f -> {
                    assertThat(f.taskId()).isEqualTo(2);
                    assertThat(f.severity()).isEqualTo(Checks.WARNING);
                    assertThat(f.message()).contains("-2 days");
                });
        assertThat(r.findings()).filteredOn(f -> f.rule().equals("overallocated"))
                .singleElement().satisfies(f -> {
                    assertThat(f.resourceId()).isEqualTo(4);
                    assertThat(f.resource()).isEqualTo("Інженер IoT");
                    assertThat(f.taskId()).isNull();
                    assertThat(f.message()).contains("from 2026-11-13 to 2026-11-24", "8 working days",
                            "peak 200% of 100%", "119 h of work for 64 h available", "tasks 13, 14");
                });
        assertThat(Checks.table(r).text()).contains("R4", "Інженер IoT");
    }
}
