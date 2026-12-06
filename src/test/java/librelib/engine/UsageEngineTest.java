package librelib.engine;

import com.projectlibre1.pm.scheduling.ConstraintType;
import com.projectlibre1.pm.task.NormalTask;
import com.projectlibre1.pm.task.Task;
import librelib.report.Checks;
import librelib.report.Json;
import librelib.report.Period;
import librelib.report.Snapshot;
import librelib.report.Usage;
import librelib.report.UsageTables;
import librelib.spec.ChangeSet;
import librelib.spec.SpecIO;
import librelib.testing.EngineTest;
import librelib.testing.NewJvm;
import librelib.testing.Snapshots;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Lab 4 (M6): critical path and slack, timephased work (Resource Usage, Task Usage) and over-allocations, on the
 * course work file and on the Lab 4 examples (docs/decisions.md D50–D53).
 */
@EngineTest
class UsageEngineTest {

    static final Path COURSEWORK = Path.of("src/test/resources/pods/bsms_coursework.pod");
    /** The course work before its second IoT engineer: the gateway (row 14) on «Інженер IoT» too. */
    static final Path CONFLICT = Path.of("src/test/resources/changes/coursework_conflict.yaml");

    @TempDir
    Path tmp;

    private static Usage.ResourceUsage resource(Usage u, String name) {
        return u.resources().stream().filter(r -> r.name().equals(name)).findFirst().orElseThrow();
    }

    private static List<Double> first(List<Double> values, int n) {
        return values.subList(0, n);
    }

    private static List<Double> hours(double... values) {
        return java.util.Arrays.stream(values).boxed().toList();
    }

    @Test
    void courseWorkHoursPerWeekAreItsTable36() throws Exception {
        PodSession cw = PodSession.open(COURSEWORK);
        Usage u = UsageReader.read(cw, UsageReader.Options.of(Period.week));
        assertThat(u.by()).isEqualTo("week");
        assertThat(u.periods()).startsWith("2026-10-05", "2026-10-12").endsWith("2026-12-21");
        // the course work's table 3.6 (hours per week, from the week of 05.10)
        assertThat(first(resource(u, "Інженер IoT").work(), 8)).isEqualTo(hours(0, 40, 6, 26, 22, 26, 40, 14));
        assertThat(resource(u, "Інженер IoT").total()).isEqualTo(174);
        assertThat(first(resource(u, "Інженер IoT (шлюз)").work(), 8)).isEqualTo(hours(0, 0, 0, 0, 0, 2, 40, 14));
        assertThat(first(resource(u, "Менеджер проєкту").work(), 1)).isEqualTo(hours(16));
        assertThat(first(resource(u, "Бізнес-аналітик").work(), 3)).isEqualTo(hours(32, 8, 32));
        assertThat(first(resource(u, "Архітектор IoT-системи").work(), 5)).isEqualTo(hours(0, 0, 2, 40, 14));
        assertThat(first(resource(u, "Backend-розробник").work(), 9)).isEqualTo(hours(0, 0, 0, 0, 26, 14, 6, 40, 14));
        assertThat(resource(u, "QA-інженер").work().subList(9, 12)).isEqualTo(hours(34, 40, 6));
        assertThat(resource(u, "DevOps-інженер").work().subList(6, 8)).isEqualTo(hours(6, 14));
        assertThat(resource(u, "Технічний письменник").work().subList(10, 12)).isEqualTo(hours(26, 6));
        assertThat(resource(u, "Frontend-розробник").work().subList(7, 10)).isEqualTo(hours(10, 40, 6));
        // material resources have no timephased work: not listed
        assertThat(u.resources()).extracting(Usage.ResourceUsage::name).doesNotContain("Комплект датчиків");
        // every work resource's series adds up to its total, and Task Usage to the same hours
        for (Usage.ResourceUsage r : u.resources()) {
            assertThat(r.work().stream().mapToDouble(Double::doubleValue).sum()).isCloseTo(r.total(),
                    org.assertj.core.data.Offset.offset(0.01));
        }
        double tasks = u.tasks().stream().filter(t -> t.level() == 0).mapToDouble(Usage.TaskUsage::total).sum();
        double resources = u.resources().stream().mapToDouble(Usage.ResourceUsage::total).sum();
        assertThat(tasks).isCloseTo(resources, org.assertj.core.data.Offset.offset(0.01));
        // the file as it is has no over-allocation: the course work had already hired the second engineer
        assertThat(u.overallocations()).isEmpty();
        assertThat(u.resources()).noneMatch(Usage.ResourceUsage::overallocated);

        // slack as in the course work: only row 10 (the server data model) has slack
        List<Snapshot.TaskRow> rows = Extractor.snapshot(cw, Extractor.Sections.NONE.withTasks()).tasks();
        Snapshot.TaskRow row10 = rows.get(9);
        assertThat(row10.totalSlack()).isEqualTo("4 days");
        assertThat(row10.freeSlack()).isEqualTo("4 days");
        assertThat(row10.critical()).isFalse();
        assertThat(rows).filteredOn(t -> !t.summary() && t.id() != 10)
                .allSatisfy(t -> assertThat(t.totalSlack()).as(t.name()).isEqualTo("0 days"));
    }

    @Test
    void courseWorkConflictBeforeTheSecondEngineer() throws Exception {
        PodSession cw = PodSession.open(COURSEWORK);
        Applier.apply(cw, SpecIO.readChanges(CONFLICT));
        Usage day = UsageReader.read(cw, UsageReader.Options.of(Period.day));
        assertThat(day.overallocations()).singleElement().satisfies(o -> {
            assertThat(o.resource()).isEqualTo("Інженер IoT");
            assertThat(o.from()).isEqualTo("2026-11-13");
            assertThat(o.to()).isEqualTo("2026-11-24");
            assertThat(o.days()).isEqualTo(8);
            assertThat(o.peak()).isEqualTo("200%");
            assertThat(o.maxUnits()).isEqualTo("100%");
            assertThat(o.available()).isEqualTo(64);
            assertThat(o.work()).isEqualTo(118);
            assertThat(o.taskIds()).containsExactly(13L, 14L);
        });
        Usage week = UsageReader.read(cw, UsageReader.Options.of(Period.week));
        Usage.ResourceUsage ioteng = resource(week, "Інженер IoT");
        assertThat(ioteng.total()).isEqualTo(230);
        assertThat(ioteng.peak()).isEqualTo("200%");
        assertThat(ioteng.overallocated()).isTrue();
        assertThat(week.periods().get(6)).isEqualTo("2026-11-16");
        assertThat(ioteng.work().get(6)).isEqualTo(80); // 40 h available that week
        assertThat(ioteng.available().get(6)).isEqualTo(40);
        // check reports it as a warning naming the period, the peak and the tasks
        Checks.Report report = Checks.run(Extractor.snapshot(cw, Extractor.Sections.NONE.withProject().withTasks())
                .withUsage(day));
        assertThat(report.errors()).isZero();
        assertThat(report.findings()).filteredOn(f -> f.rule().equals("overallocated")).singleElement()
                .satisfies(f -> assertThat(f.message()).contains("2026-11-13", "2026-11-24", "peak 200%",
                        "tasks 13, 14"));
    }

    /** Applies a change set, saves, and checks that the session showed what the file shows (D48). */
    private Path apply(Path pod, String changes, String name) throws Exception {
        PodSession session = PodSession.open(pod);
        ChangeSet c = SpecIO.readChanges(Path.of(changes));
        assertThat(Applier.apply(session, c).warnings()).isEmpty();
        Path out = session.save(tmp.resolve(name + ".pod"), false);
        Path guiCheck = Path.of("build/gui-check/" + name + ".pod");
        Files.createDirectories(guiCheck.getParent());
        Files.copy(out, guiCheck, StandardCopyOption.REPLACE_EXISTING);
        assertThat(Json.write(Extractor.snapshot(session, Extractor.Sections.ALL)))
                .isEqualTo(Json.write(NewJvm.reopen(out)));
        return out;
    }

    /** {@code show --usage --task-usage -f json} in a fresh JVM. */
    private static Usage usageInNewJvm(Path pod, String by) throws Exception {
        NewJvm.Result r = NewJvm.librelib("show", pod.toAbsolutePath().toString(), "--usage", "--task-usage", "--by",
                by, "-f", "json");
        assertThat(r.exitCode()).as(r.stderr()).isZero();
        return Json.readSnapshot(r.stdout()).usage();
    }

    @Test
    void lab4ExamplesOverallocationAndTwoFixes() throws Exception {
        Path lab3 = Builder.build(SpecIO.read(Path.of("examples/lab3.yaml"))).save(tmp.resolve("lab3.pod"), false);
        Snapshot lab3Golden = Json.readSnapshot(Files.readString(Path.of("src/test/resources/expected/lab3.json"),
                StandardCharsets.UTF_8));

        Path lab4 = apply(lab3, "examples/lab4_changes.yaml", "lab4_overallocation");
        Snapshot s4 = NewJvm.reopen(lab4);
        // ProjectLibre does not level: the dates stay those of Lab 3
        assertThat(s4.tasks()).extracting(Snapshot.TaskRow::start, Snapshot.TaskRow::finish)
                .isEqualTo(lab3Golden.tasks().stream().map(t -> tuple(t.start(), t.finish())).toList());
        assertThat(s4.resources()).extracting(Snapshot.ResourceRow::key).doesNotContain("gw").hasSize(12);
        Usage u4 = usageInNewJvm(lab4, "week");
        assertThat(u4.overallocations()).singleElement().satisfies(o -> {
            assertThat(o.resourceKey()).isEqualTo("ioteng");
            assertThat(o.from()).isEqualTo("2026-11-13");
            assertThat(o.to()).isEqualTo("2026-11-24");
            assertThat(o.days()).isEqualTo(8);
            assertThat(o.peak()).isEqualTo("200%");
            assertThat(o.work()).isEqualTo(119);
            assertThat(o.available()).isEqualTo(64);
        });
        assertThat(resource(u4, "Інженер IoT").total()).isEqualTo(222);
        Snapshots.assertMatches("lab4_usage", new Snapshot(null, null, null, null, null, null, u4));

        // check: a warning (exit 0), an error with --strict
        NewJvm.Result check = NewJvm.librelib("check", lab4.toString());
        assertThat(check.exitCode()).as(check.stderr()).isZero();
        assertThat(check.stdout()).contains("overallocated", "Інженер IoT", "2026-11-13", "2026-11-24", "0 errors, 1 warning");
        assertThat(NewJvm.librelib("check", lab4.toString(), "--strict").exitCode()).isEqualTo(1);

        // fix 1: a second engineer → exactly the Lab 3 file
        Path fix1 = apply(lab4, "examples/lab4_fix_engineer_changes.yaml", "lab4_fix_second_engineer");
        Snapshots.assertMatches("lab3", NewJvm.reopen(fix1));
        Usage u1 = usageInNewJvm(fix1, "day");
        assertThat(u1.overallocations()).isEmpty();
        assertThat(resource(u1, "Інженер IoT").total()).isEqualTo(166);
        assertThat(resource(u1, "Інженер IoT").peak()).isEqualTo("100%");

        // fix 2: the gateway after the control points → no over-allocation, 7 working days later
        Path fix2 = apply(lab4, "examples/lab4_fix_delay_changes.yaml", "lab4_fix_delay");
        Snapshot s2 = NewJvm.reopen(fix2);
        assertThat(s2.project().finish()).isEqualTo("2026-12-30 16:00");
        Snapshot.TaskRow points = s2.tasks().stream().filter(t -> "points".equals(t.key())).findFirst().orElseThrow();
        Snapshot.TaskRow gateway = s2.tasks().stream().filter(t -> "gateway".equals(t.key())).findFirst().orElseThrow();
        assertThat(gateway.predecessors()).isEqualTo(String.valueOf(points.id()));
        assertThat(gateway.start()).isEqualTo(points.finish());
        assertThat(gateway.critical()).isTrue();
        assertThat(usageInNewJvm(fix2, "day").overallocations()).isEmpty();
        assertThat(NewJvm.librelib("check", fix2.toString(), "--strict").exitCode()).isZero();
    }

    @Test
    void negativeSlackFromAConstraint() throws Exception {
        PodSession s = Builder.build(SpecIO.read(Path.of("examples/lab3.yaml")));
        // Finish No Later Than a day before m2's date: earlier than its predecessors allow
        Task m2 = s.tasks().stream().filter(t -> "m2".equals(Fields.text(t, Extractor.KEY_FIELD))).findFirst()
                .orElseThrow();
        long finish = m2.getEnd();
        LocalDateTime limit = Times.fromMillis(finish).minusDays(1);
        ((NormalTask) m2).setScheduleConstraintAndUpdate(ConstraintType.FNLT,
                Times.toMillis(limit));
        s.recalculate();
        assertThat(m2.getConstraintType()).isEqualTo(
                ConstraintType.FNLT);
        Snapshot snap = Extractor.snapshot(s, Extractor.Sections.NONE.withProject().withTasks());
        Snapshot.TaskRow row = snap.tasks().stream().filter(t -> "m2".equals(t.key())).findFirst().orElseThrow();
        // ProjectLibre honours the constraint (m2 moves to its date), so the tasks before m2 are late: negative slack
        assertThat(row.finish()).isEqualTo(Times.format(Times.toMillis(limit)));
        List<Snapshot.TaskRow> late = snap.tasks().stream()
                .filter(t -> !t.summary() && UsageTables.isNegative(t.totalSlack())).toList();
        assertThat(late).extracting(Snapshot.TaskRow::key).contains("gateway", "storage");
        assertThat(late).allSatisfy(t -> assertThat(t.critical()).as(t.name()).isTrue());
        Checks.Report report = Checks.run(snap);
        assertThat(report.findings()).filteredOn(f -> f.rule().equals("negative-slack"))
                .extracting(Checks.Finding::taskId).containsExactlyElementsOf(late.stream().map(Snapshot.TaskRow::id).toList());
        assertThat(UsageTables.criticalSummary(snap.tasks()).text()).contains("Negative slack",
                late.get(0).id() + " (-");
    }

    @Test
    void showAndRenderInANewJvm() throws Exception {
        PodSession cw = PodSession.open(COURSEWORK);
        Applier.apply(cw, SpecIO.readChanges(CONFLICT));
        Path pod = cw.save(tmp.resolve("cw_conflict.pod"), false);
        Files.copy(pod, Path.of("build/gui-check/cw_conflict.pod"), StandardCopyOption.REPLACE_EXISTING);

        NewJvm.Result usage = NewJvm.librelib("show", pod.toString(), "--usage", "--by", "week");
        assertThat(usage.exitCode()).as(usage.stderr()).isZero();
        assertThat(usage.stdout()).contains("Resource usage (hours per week", "Інженер IoT", "200% !", "80!",
                "Over-allocations", "2026-11-13", "2026-11-24");
        NewJvm.Result csv = NewJvm.librelib("show", pod.toString(), "--usage", "--by", "week", "-f", "csv");
        assertThat(csv.stdout()).startsWith("row,resource_id,resource_key,resource,task_id,task_key,task,total,"
                + "2026-10-05,2026-10-12,");
        NewJvm.Result critical = NewJvm.librelib("show", pod.toString(), "--critical", "-f", "md");
        assertThat(critical.stdout()).contains("### Critical path and slack", "| Total slack |", "4 days",
                "Tasks with slack (total) | 10 (4 days)");
        NewJvm.Result bad = NewJvm.librelib("show", pod.toString(), "--by", "week");
        assertThat(bad.exitCode()).isEqualTo(2);

        for (String view : List.of("resource-chart", "resource-usage", "task-usage")) {
            Path out = tmp.resolve("cw_" + view + ".png");
            NewJvm.Result r = NewJvm.librelib("render", pod.toString(), "--view", view, "-o", out.toString(), "--by",
                    "week");
            assertThat(r.exitCode()).as(r.stderr()).isZero();
            assertThat(r.stdout()).contains("Wrote", view, "1 page");
            assertThat(out).exists();
        }
        NewJvm.Result material = NewJvm.librelib("render", pod.toString(), "--view", "resource-chart", "--resource",
                "Комплект датчиків", "-o", tmp.resolve("x.png").toString());
        assertThat(material.exitCode()).isEqualTo(2);
        assertThat(material.stderr()).contains("no work resource", "material resources have no timephased work");
        NewJvm.Result taskFilter = NewJvm.librelib("render", pod.toString(), "--view", "task-usage", "--resource",
                "Інженер IoT", "-o", tmp.resolve("y.png").toString());
        assertThat(taskFilter.exitCode()).isEqualTo(2);
    }
}
