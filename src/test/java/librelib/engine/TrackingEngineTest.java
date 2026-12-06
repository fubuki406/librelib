package librelib.engine;

import librelib.report.Checks;
import librelib.report.Json;
import librelib.report.Snapshot;
import librelib.report.SnapshotTables;
import librelib.report.Table;
import librelib.report.TrackingTables;
import librelib.spec.ChangeSet;
import librelib.spec.SpecException;
import librelib.spec.SpecIO;
import librelib.spec.SpecProblem;
import librelib.testing.EngineTest;
import librelib.testing.NewJvm;
import librelib.testing.Snapshots;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/**
 * M7 (Lab 5): baseline, Update Project, progress, pauses, constraints and deadlines, applied as steps, saved and
 * re-opened in a fresh JVM (D8); what the session shows is what the file holds (D48).
 */
@EngineTest
class TrackingEngineTest {

    @TempDir
    Path tmp;

    private Path lab3() throws Exception {
        return Builder.build(SpecIO.read(Path.of("examples/lab3.yaml"))).save(tmp.resolve("lab3.pod"), false);
    }

    private Snapshot applyAndReopen(Path pod, ChangeSet changes, String name) throws Exception {
        PodSession session = PodSession.open(pod);
        Applier.Result result = Applier.apply(session, changes);
        assertThat(result.warnings()).as("warnings").isEmpty();
        return saveAndReopen(session, name);
    }

    private Snapshot saveAndReopen(PodSession session, String name) throws Exception {
        Path out = session.save(tmp.resolve(name + ".pod"), false);
        Path guiCheck = Path.of("build/gui-check/" + name + ".pod");
        Files.createDirectories(guiCheck.getParent());
        Files.copy(out, guiCheck, StandardCopyOption.REPLACE_EXISTING);
        Snapshot inMemory = Extractor.snapshot(session, Extractor.Sections.ALL);
        Snapshot reopened = NewJvm.reopen(out);
        assertThat(Json.write(inMemory)).as("session vs re-opened file").isEqualTo(Json.write(reopened));
        return reopened;
    }

    private static Snapshot.TaskRow task(Snapshot s, String key) {
        return s.tasks().stream().filter(t -> key.equals(t.key())).findFirst().orElseThrow();
    }

    /**
     * The acceptance of M7: Lab 3 + lab5_changes reproduces the course work's Lab 5 values: the sensors task has
     * 46 h and costs 265 300 against a baseline of 260 900, and the project's actual cost is 160 650.
     */
    @Test
    void lab5ReproducesTheCourseWork() throws Exception {
        Snapshot s = applyAndReopen(lab3(), SpecIO.readChanges(Path.of("examples/lab5_changes.yaml")), "lab5");

        Snapshot.TaskRow sensors = task(s, "sensors");
        assertThat(sensors.work()).isEqualTo("46 hours");
        assertThat(sensors.duration()).isEqualTo("5.75 days");
        assertThat(sensors.cost()).isEqualTo(265_300.0);
        assertThat(sensors.baseline().cost()).isEqualTo(260_900.0);
        assertThat(sensors.baseline().work()).isEqualTo("38 hours");
        assertThat(sensors.baseline().costVariance()).isEqualTo(4_400.0);
        assertThat(sensors.progress().percentComplete()).isEqualTo("50%");
        assertThat(sensors.progress().actualCost()).isEqualTo(132_650.0);
        assertThat(sensors.progress().remainingCost()).isEqualTo(132_650.0);
        assertThat(sensors.finish()).isEqualTo("2026-10-20 16:00");
        assertThat(sensors.baseline().finish()).isEqualTo("2026-10-19 16:00");

        for (String done : List.of("start", "req", "params")) {
            assertThat(task(s, done).progress().percentComplete()).as(done).isEqualTo("100%");
            assertThat(task(s, done).progress().actualFinish()).as(done).isEqualTo(task(s, done).finish());
        }
        assertThat(task(s, "req").progress().actualCost()).isEqualTo(16_480.0);
        assertThat(task(s, "params").progress().actualCost()).isEqualTo(11_520.0);

        Snapshot.TaskRow spec = task(s, "spec");
        assertThat(spec.constraint()).isEqualTo("must_start_on");
        assertThat(spec.constraintDate()).isEqualTo("2026-10-23 08:00");
        assertThat(spec.start()).isEqualTo("2026-10-23 08:00");
        assertThat(spec.finish()).isEqualTo("2026-10-28 17:00");
        assertThat(task(s, "arch").progress()).isNull();

        assertThat(s.statistics().actualCost()).isEqualTo(160_650.0);
        assertThat(s.statistics().baselineCost()).isEqualTo(635_700.0);
        assertThat(s.statistics().cost()).isEqualTo(640_100.0);
        assertThat(s.statistics().baselineFinish()).isEqualTo("2026-12-21 16:00");
        assertThat(s.project().statusDate()).isEqualTo("2026-10-13 17:00");

        // the phase row of the cost table: sums of its sub-tasks, as the GUI's Cost table shows
        Table costs = TrackingTables.costs(s.tasks(), SnapshotTables.Style.CSV);
        List<String> phase = costs.rows().get(1);
        assertThat(phase.get(2)).isEqualTo("Визначення вимог");
        assertThat(phase.subList(5, 10)).containsExactly("308660.00", "160650.00", "148010.00", "304260.00",
                "4400.00");
        assertThat(costs.rows().get(costs.rows().size() - 1).subList(5, 11))
                .containsExactly("640100.00", "160650.00", "479450.00", "635700.00", "4400.00", "662 hours");
        assertThat(Checks.run(s).findings()).isEmpty();
        Snapshots.assertMatches("lab5", s);
    }

    /** A real pause (ProjectLibre's split): the work stays 38 h, the task ends a working day later. */
    @Test
    void pauseSplitsTheRemainingWork() throws Exception {
        Snapshot s = applyAndReopen(lab3(), SpecIO.readChanges(Path.of("examples/lab5_pause_changes.yaml")),
                "lab5_pause");
        Snapshot.TaskRow sensors = task(s, "sensors");
        assertThat(sensors.work()).isEqualTo("38 hours");
        assertThat(sensors.duration()).isEqualTo("5.75 days");
        assertThat(sensors.finish()).isEqualTo("2026-10-20 16:00");
        assertThat(sensors.baseline().finish()).isEqualTo("2026-10-19 16:00");
        // ProjectLibre prorates the kit's cost per use by its average units over the span, gap included (D56)
        assertThat(sensors.cost()).isCloseTo(219_160.87, within(0.01));
        assertThat(sensors.progress().stop()).isNotNull();
        assertThat(sensors.progress().resume()).isNotNull();
    }

    /** A build spec's steps run on the built plan: baseline, actual dates, % complete with a resume date. */
    @Test
    void buildSpecWithSteps() throws Exception {
        List<SpecProblem> warnings = new java.util.ArrayList<>();
        PodSession session = Builder.build(SpecIO.read(Path.of("src/test/resources/specs/tracking_steps.yaml")),
                warnings);
        assertThat(warnings).isEmpty();
        Snapshot s = saveAndReopen(session, "tracking_steps");
        assertThat(task(s, "a").progress().percentComplete()).isEqualTo("100%");
        assertThat(task(s, "a").progress().actualStart()).isEqualTo("2026-10-05 08:00");
        assertThat(task(s, "a").progress().actualFinish()).isEqualTo("2026-10-06 17:00");
        Snapshot.TaskRow b = task(s, "b");
        assertThat(b.progress().percentComplete()).isEqualTo("25%");
        assertThat(b.work()).isEqualTo("32 hours");
        assertThat(b.baseline().finish()).isEqualTo("2026-10-12 17:00");
        assertThat(b.finish()).isEqualTo("2026-10-14 17:00");
        assertThat(task(s, "c").deadline()).isEqualTo("2026-10-14 17:00");
        assertThat(Checks.run(s).findings()).extracting(Checks.Finding::rule).contains("missed-deadline")
                .doesNotContain("progress-without-baseline");
    }

    /** Every constraint type survives a save, and a dump writes constraints and deadlines back into the spec. */
    @Test
    void constraintsAndDeadlines() throws Exception {
        PodSession session = Builder.build(SpecIO.read(Path.of("src/test/resources/specs/constraints.yaml")));
        Snapshot s = saveAndReopen(session, "constraints");
        assertThat(task(s, "a").constraint()).isNull();
        assertThat(task(s, "b").constraint()).isEqualTo("alap");
        assertThat(task(s, "b").constraintDate()).isNull();
        assertThat(task(s, "c").constraint()).isEqualTo("must_start_on");
        assertThat(task(s, "c").start()).isEqualTo("2026-10-12 08:00");
        // ProjectLibre keeps a constraint date as the next working instant: 17:00 → 08:00 next day, 13:00 → 12:00
        assertThat(task(s, "d").constraintDate()).isEqualTo("2026-10-15 08:00");
        assertThat(task(s, "d").finish()).isEqualTo("2026-10-14 17:00");
        assertThat(task(s, "e").start()).isEqualTo("2026-10-15 08:00");
        assertThat(task(s, "f").constraintDate()).isEqualTo("2026-10-16 12:00");
        assertThat(task(s, "g").constraint()).isEqualTo("finish_no_earlier_than");
        assertThat(task(s, "h").constraint()).isEqualTo("finish_no_later_than");
        assertThat(task(s, "h").constraintDate()).isEqualTo("2026-10-21 12:00");
        assertThat(task(s, "h").deadline()).isEqualTo("2026-10-09 17:00");
        assertThat(s.tasks().stream().filter(t -> t.name().equals("Phase")).findFirst().orElseThrow().deadline())
                .isEqualTo("2026-10-30 17:00");

        Dumper.Dump dump = Dumper.dump(PodSession.open(tmp.resolve("constraints.pod")), false);
        assertThat(dump.notes()).isEmpty();
        String yaml = librelib.spec.SpecWriter.write(dump.spec(), List.of());
        assertThat(yaml).contains("  constraint:\n    type: must_start_on\n    date: 2026-10-12T08:00\n")
                .contains("deadline: 2026-10-09");
    }

    /** Save and clear the baseline of selected tasks; Update Project in its other modes. */
    @Test
    void baselineSelectionAndUpdateProjectModes() throws Exception {
        ChangeSet c = SpecIO.parseChanges("""
                steps:
                  - baseline: save
                  - baseline: {action: clear, tasks: [Визначення вимог]}
                  - update_project: {complete_through: 2026-10-09, progress: all_or_nothing}
                  - update_project: {reschedule_after: 2026-10-20, tasks: [proto]}
                """);
        Snapshot s = applyAndReopen(lab3(), c, "tracking_modes");
        assertThat(task(s, "req").baseline()).as("cleared with its phase").isNull();
        assertThat(task(s, "sensors").baseline()).isNull();
        assertThat(task(s, "arch").baseline()).isNotNull();
        assertThat(task(s, "req").progress().percentComplete()).as("ends 10-07").isEqualTo("100%");
        assertThat(task(s, "params").progress()).as("ends 10-12: 0 % with all_or_nothing").isNull();
        assertThat(task(s, "start").progress()).isNotNull();
    }

    /** The CLI in a fresh JVM: apply with steps, `show --costs`, `--tracking`, `render --view tracking-gantt`. */
    @Test
    void cliShowsAndDrawsTracking() throws Exception {
        Path lab3 = lab3();
        Path lab5 = tmp.resolve("cli_lab5.pod");
        NewJvm.Result a = NewJvm.librelib("apply", lab3.toString(), "examples/lab5_changes.yaml", "-o",
                lab5.toString());
        assertThat(a.exitCode()).as(a.stderr()).isZero();
        assertThat(a.stdout()).contains("1 baseline saved", "1 project update", "2 task progress entries", "2 steps");
        NewJvm.Result costs = NewJvm.librelib("show", lab5.toString(), "--costs", "-f", "csv");
        assertThat(costs.exitCode()).as(costs.stderr()).isZero();
        assertThat(costs.stdout()).contains("5,sensors,Вибір сенсорів для контрольних точок,false,50%,"
                + "265300.00,132650.00,132650.00,260900.00,4400.00,46 hours")
                .contains(",,Project,true,,640100.00,160650.00,479450.00,");
        NewJvm.Result tracking = NewJvm.librelib("show", lab5.toString(), "--tracking");
        assertThat(tracking.exitCode()).as(tracking.stderr()).isZero();
        assertThat(tracking.stdout()).contains("must_start_on 2026-10-23 08:00", "Baseline Finish");
        Path svg = tmp.resolve("tracking.svg");
        NewJvm.Result r = NewJvm.librelib("render", lab5.toString(), "--view", "tracking-gantt", "-o", svg.toString());
        assertThat(r.exitCode()).as(r.stderr()).isZero();
        assertThat(Files.readString(svg)).contains("Baseline Start", "Baseline Finish", "10/19/26");
        Files.createDirectories(Path.of("build/render-check"));
        NewJvm.librelib("render", lab5.toString(), "--view", "tracking-gantt", "-o",
                "build/render-check/lab5-tracking.png");
        NewJvm.Result none = NewJvm.librelib("render", lab3.toString(), "--view", "tracking-gantt", "-o",
                tmp.resolve("x.png").toString());
        assertThat(none.exitCode()).isEqualTo(2);
        assertThat(none.stderr()).contains("has none");
        NewJvm.Result csvTwo = NewJvm.librelib("show", lab5.toString(), "--costs", "--tracking", "-f", "csv");
        assertThat(csvTwo.exitCode()).isEqualTo(2);
    }

    /** Problems of a step are reported with its path; nested steps are refused. */
    @Test
    void stepErrorsHaveTheirPath() throws Exception {
        Path pod = lab3();
        ChangeSet bad = SpecIO.parseChanges("""
                steps:
                  - baseline: save
                  - tasks:
                      - {ref: arch, pause: 1d}
                """);
        assertThatThrownBy(() -> Applier.apply(PodSession.open(pod), bad))
                .isInstanceOfSatisfying(SpecException.class, e -> assertThat(e.problems())
                        .extracting(SpecProblem::path).containsExactly("steps[1].tasks[0].pause"));
        ChangeSet nested = SpecIO.parseChanges("steps: [{steps: [{baseline: save}]}]");
        assertThatThrownBy(() -> Applier.apply(PodSession.open(pod), nested))
                .isInstanceOfSatisfying(SpecException.class, e -> assertThat(e.problems())
                        .extracting(SpecProblem::path).containsExactly("steps[0].steps"));
    }
}
