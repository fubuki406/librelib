package librelib.cli;

import librelib.report.Snapshot;
import librelib.testing.EngineTest;
import librelib.testing.NewJvm;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs the CLI through {@code librelib.boot.Main} in a fresh JVM, like the installed launcher. */
@EngineTest
class CliEngineTest {

    static final String COURSEWORK = "src/test/resources/pods/bsms_coursework.pod";

    @Test
    void doctorPasses() throws Exception {
        NewJvm.Result r = NewJvm.librelib("doctor");
        assertThat(r.stdout()).contains("[ OK ] ProjectLibre", "[ OK ] Smoke test", "Result: OK");
        assertThat(r.exitCode()).as(r.stdout() + r.stderr()).isZero();
        // ProjectLibre's own console chatter must not leak into librelib's output.
        assertThat(r.stdout() + r.stderr()).doesNotContain("Serialization...", "Loading");
    }

    @Test
    void doctorFailsWhenProjectLibreIsMissing() throws Exception {
        NewJvm.Result r = NewJvm.librelib("doctor", "--projectlibre", "does-not-exist");
        assertThat(r.exitCode()).isEqualTo(ExitCodes.ENGINE);
        assertThat(r.stdout()).contains("[FAIL] ProjectLibre", "does-not-exist");
    }

    @Test
    void showReadsCourseWorkInFreshJvm() throws Exception {
        Snapshot s = NewJvm.reopen(Path.of("src/test/resources/pods/bsms_coursework.pod"));
        assertThat(s.project().taskCount()).isEqualTo(23);
        assertThat(s.project().name()).isEqualTo("BSMS");
    }

    @Test
    void engineErrorsGiveExitCode2() throws Exception {
        NewJvm.Result r = NewJvm.librelib("show", "build.gradle.kts");
        assertThat(r.exitCode()).isEqualTo(ExitCodes.ENGINE);
        assertThat(r.stderr()).contains("not a ProjectLibre .pod");
    }

    @Test
    void renderWritesPagesAndReportsBadOptions(@TempDir Path tmp) throws Exception {
        Path png = tmp.resolve("cw.png");
        NewJvm.Result r = NewJvm.librelib("render", COURSEWORK, "-o", png.toString(), "--width", "1000");
        assertThat(r.exitCode()).as(r.stderr()).isZero();
        assertThat(r.stdout()).contains("Wrote", "cw-1.png", "gantt", "pages of");
        assertThat(tmp.resolve("cw-1.png")).exists();
        assertThat(tmp.resolve("cw-2.png")).exists();

        Path svg = tmp.resolve("net.svg");
        NewJvm.Result n = NewJvm.librelib("render", COURSEWORK, "--view", "network", "-o", svg.toString(),
                "--date-format", "dd.MM.yy");
        assertThat(n.exitCode()).as(n.stderr()).isZero();
        assertThat(Files.readString(svg, StandardCharsets.UTF_8)).contains(">06.10.26<");

        NewJvm.Result bad = NewJvm.librelib("render", COURSEWORK, "-o", png.toString(), "--columns", "name,colour");
        assertThat(bad.exitCode()).isEqualTo(ExitCodes.ENGINE);
        assertThat(bad.stderr()).contains("unknown column \"colour\"");
        NewJvm.Result scale = NewJvm.librelib("render", COURSEWORK, "-o", png.toString(), "--scale", "years");
        assertThat(scale.exitCode()).isEqualTo(ExitCodes.ENGINE);
        assertThat(scale.stderr()).contains("unknown scale");
    }

    @Test
    void buildThenShowInAllFormats(@TempDir Path tmp) throws Exception {
        Path pod = tmp.resolve("lab1.pod");
        NewJvm.Result b = NewJvm.librelib("build", "examples/lab1.yaml", "-o", pod.toString());
        assertThat(b.exitCode()).as(b.stderr()).isZero();
        assertThat(b.stdout()).contains("Wrote", "19 tasks", "2026-10-06 08:00 → 2026-10-21 09:00");

        NewJvm.Result table = NewJvm.librelib("show", pod.toString());
        assertThat(table.exitCode()).isZero();
        assertThat(table.stdout()).contains("Project", "Statistics", "Tasks", "Calendar \"Standard\" (used by project)",
                "Вибір сенсорів для контрольних точок", "2026-10-14  non-working");

        NewJvm.Result md = NewJvm.librelib("show", pod.toString(), "--tasks", "-f", "md");
        assertThat(md.stdout()).startsWith("### Tasks")
                .contains("| 4 | Вибір сенсорів для контрольних точок | 4.75 days | 2026-10-06 08:00 | 2026-10-12 15:00 |  |  | sensors |");

        NewJvm.Result csv = NewJvm.librelib("show", pod.toString(), "-f", "CSV");
        assertThat(csv.stdout()).startsWith("id,key,outline,wbs,level,name,summary,milestone,estimated,duration,"
                        + "start,finish,predecessors,successors,notes,type,effort_driven,work,cost,fixed_cost,"
                        + "fixed_cost_accrual,resource_names,critical,total_slack,free_slack,early_start,early_finish,"
                        + "late_start,late_finish\r\n")
                .contains("7,arch,7,,0,Проєктування архітектури системи,false,false,true,7 days?,");

        Path out = tmp.resolve("stats.md");
        NewJvm.Result file = NewJvm.librelib("show", pod.toString(), "--stats", "-f", "md", "-o", out.toString());
        assertThat(file.exitCode()).isZero();
        assertThat(file.stdout()).isEmpty();
        assertThat(Files.readString(out, StandardCharsets.UTF_8)).contains("| Finish | 2026-10-21 09:00 |");

        NewJvm.Result json = NewJvm.librelib("show", pod.toString(), "--project", "-f", "json");
        assertThat(json.stdout()).contains("\"hours_per_day\" : 8.0").doesNotContain("\"tasks\"");
    }

    @Test
    void buildReportsSpecProblemsWithExitCode1(@TempDir Path tmp) throws Exception {
        Path spec = Files.writeString(tmp.resolve("bad.yaml"),
                "project: {name: X, start: 2026-10-01}\ntasks:\n  - {name: A, duration: 2x}\n");
        NewJvm.Result r = NewJvm.librelib("build", spec.toString(), "-o", tmp.resolve("x.pod").toString());
        assertThat(r.exitCode()).isEqualTo(ExitCodes.FINDINGS);
        assertThat(r.stderr()).contains("error: tasks[0].duration: bad duration \"2x\"");
        assertThat(tmp.resolve("x.pod")).doesNotExist();

        NewJvm.Result dry = NewJvm.librelib("build", "examples/lab1_saturday_calendar.yaml", "--dry-run");
        assertThat(dry.exitCode()).isZero();
        assertThat(dry.stdout()).contains("dry run");
    }

    @Test
    void showRejectsCsvWithSeveralSections() throws Exception {
        NewJvm.Result r = NewJvm.librelib("show", COURSEWORK, "--tasks", "--stats", "-f", "csv");
        assertThat(r.exitCode()).isEqualTo(ExitCodes.ENGINE);
        assertThat(r.stderr()).contains("CSV prints one section");
    }

    @Test
    void usageErrorsGiveExitCode2() throws Exception {
        NewJvm.Result r = NewJvm.librelib("no-such-command");
        assertThat(r.exitCode()).isEqualTo(ExitCodes.ENGINE);
    }

    @Test
    void checkReportsLabRulesWithExitCodes(@TempDir Path tmp) throws Exception {
        // the course work passes
        NewJvm.Result ok = NewJvm.librelib("check", COURSEWORK);
        assertThat(ok.exitCode()).as(ok.stdout() + ok.stderr()).isZero();
        assertThat(ok.stdout()).contains("Result: 0 errors, 0 warnings");

        // Lab 1 has no links yet: unlinked milestones are errors, unlinked tasks warnings
        Path lab1 = tmp.resolve("lab1.pod");
        assertThat(NewJvm.librelib("build", "examples/lab1.yaml", "-o", lab1.toString()).exitCode()).isZero();
        NewJvm.Result bad = NewJvm.librelib("check", lab1.toString());
        assertThat(bad.exitCode()).isEqualTo(ExitCodes.FINDINGS);
        assertThat(bad.stdout()).contains("milestone-unlinked", "Початок проєкту", "finish-milestone",
                "no-predecessor", "Result: 5 errors, 30 warnings");

        NewJvm.Result json = NewJvm.librelib("check", lab1.toString(), "-f", "json");
        assertThat(json.exitCode()).isEqualTo(ExitCodes.FINDINGS);
        assertThat(json.stdout()).contains("\"errors\" : 5", "\"rule\" : \"milestone-unlinked\"", "\"task_id\" : 1");

        // warnings alone pass, unless --strict
        Path warn = Files.writeString(tmp.resolve("warn.yaml"), """
                project: {name: W, start: 2026-10-05}
                tasks:
                  - {key: s, name: S, duration: 0d}
                  - {key: a, name: A, duration: 1d, after: s}
                  - {key: m1, name: M1, duration: 0d, after: a}
                  - {key: m2, name: M2, duration: 0d, after: a}
                  - {key: x, name: Loose end, duration: 1d, after: s}
                  - {key: f, name: F, duration: 0d, after: a}
                """);
        Path warnPod = tmp.resolve("warn.pod");
        assertThat(NewJvm.librelib("build", warn.toString(), "-o", warnPod.toString()).exitCode()).isZero();
        NewJvm.Result lenient = NewJvm.librelib("check", warnPod.toString(), "-f", "md");
        assertThat(lenient.exitCode()).as(lenient.stdout()).isZero();
        assertThat(lenient.stdout()).contains("| warning | no-successor | 5 | Loose end |", "**Result:** 0 errors, 1 warning");
        assertThat(NewJvm.librelib("check", warnPod.toString(), "--strict").exitCode()).isEqualTo(ExitCodes.FINDINGS);
    }

    @Test
    void resourcesAssignmentsAndResourceViews(@TempDir Path tmp) throws Exception {
        Path pod = tmp.resolve("lab3.pod");
        NewJvm.Result b = NewJvm.librelib("build", "examples/lab3.yaml", "-o", pod.toString());
        assertThat(b.exitCode()).as(b.stderr()).isZero();
        assertThat(b.stderr()).isEmpty(); // no warnings

        NewJvm.Result res = NewJvm.librelib("show", pod.toString(), "--resources");
        assertThat(res.exitCode()).isZero();
        assertThat(res.stdout()).startsWith("Resources").contains("Менеджер проєкту").contains("550/h")
                .contains("Base Calendar").doesNotContain("Tasks");
        NewJvm.Result csv = NewJvm.librelib("show", pod.toString(), "--assignments", "-f", "csv");
        assertThat(csv.stdout()).startsWith("task_id,task_key,task,resource_id,resource_key,resource,units,work,cost,")
                .contains("5,sensors,Вибір сенсорів для контрольних точок,9,kit,Комплект датчиків,1,1,240000.00,");
        NewJvm.Result md = NewJvm.librelib("show", pod.toString(), "--tasks", "-f", "md");
        assertThat(md.stdout()).contains("| Resources | Work | Cost |")
                .contains("Менеджер проєкту;Бізнес-аналітик | 32 hours | 16480.00 |");

        Path sheet = tmp.resolve("sheet.svg");
        NewJvm.Result r = NewJvm.librelib("render", pod.toString(), "--view", "resource-sheet", "-o",
                sheet.toString());
        assertThat(r.exitCode()).as(r.stderr()).isZero();
        assertThat(r.stdout()).contains("resource-sheet, 1 page");
        NewJvm.Result bad = NewJvm.librelib("render", pod.toString(), "--view", "histogram", "-o",
                tmp.resolve("x.png").toString());
        assertThat(bad.exitCode()).isEqualTo(2);
        assertThat(bad.stderr()).contains("unknown view \"histogram\"");
    }

    @Test
    void resourceViewsNeedResources(@TempDir Path tmp) throws Exception {
        Path pod = tmp.resolve("lab1.pod");
        assertThat(NewJvm.librelib("build", "examples/lab1.yaml", "-o", pod.toString()).exitCode()).isZero();
        NewJvm.Result r = NewJvm.librelib("render", pod.toString(), "--view", "rbs", "-o",
                tmp.resolve("rbs.png").toString());
        assertThat(r.exitCode()).isEqualTo(2);
        assertThat(r.stderr()).contains("the rbs view needs resources, and the file has none");
        NewJvm.Result show = NewJvm.librelib("show", pod.toString());
        assertThat(show.stdout()).doesNotContain("Resources\n").doesNotContain("Assignments");
        assertThat(NewJvm.librelib("show", pod.toString(), "-f", "json").stdout())
                .contains("\"resources\" : [ ]").contains("\"assignments\" : [ ]");
    }

    @Test
    void applyChangesInPlaceWithBackupOrToAnotherFile(@TempDir Path tmp) throws Exception {
        Path pod = tmp.resolve("lab1.pod");
        assertThat(NewJvm.librelib("build", "examples/lab1.yaml", "-o", pod.toString()).exitCode()).isZero();
        byte[] lab1 = Files.readAllBytes(pod);

        NewJvm.Result dry = NewJvm.librelib("apply", pod.toString(), "examples/lab2_changes.yaml", "--dry-run");
        assertThat(dry.exitCode()).as(dry.stderr()).isZero();
        assertThat(dry.stdout()).contains("dry run", "23 tasks", "4 tasks added");
        assertThat(Files.readAllBytes(pod)).isEqualTo(lab1);
        assertThat(tmp.resolve("lab1.pod.bak")).doesNotExist();

        Path other = tmp.resolve("lab2.pod");
        NewJvm.Result out = NewJvm.librelib("apply", pod.toString(), "examples/lab2_changes.yaml", "-o", other.toString());
        assertThat(out.exitCode()).as(out.stderr()).isZero();
        assertThat(out.stdout()).contains("Wrote", "lab2.pod", "23 tasks, 2026-10-06 08:00 → 2026-12-21 16:00");
        assertThat(Files.readAllBytes(pod)).isEqualTo(lab1);

        NewJvm.Result inPlace = NewJvm.librelib("apply", pod.toString(), "examples/lab2_changes.yaml");
        assertThat(inPlace.exitCode()).as(inPlace.stderr()).isZero();
        assertThat(Files.readAllBytes(tmp.resolve("lab1.pod.bak"))).isEqualTo(lab1);
        assertThat(NewJvm.reopen(pod).project().taskCount()).isEqualTo(23);
    }

    @Test
    void applyReportsProblemsWithPathsAndExitCode1(@TempDir Path tmp) throws Exception {
        Path pod = tmp.resolve("lab1.pod");
        assertThat(NewJvm.librelib("build", "examples/lab1.yaml", "-o", pod.toString()).exitCode()).isZero();
        byte[] lab1 = Files.readAllBytes(pod);
        Path bad = Files.writeString(tmp.resolve("bad.yaml"),
                "tasks:\n  - {ref: nope, duration: 1d}\n  - {ref: req, durtion: 2d}\n");
        NewJvm.Result r = NewJvm.librelib("apply", pod.toString(), bad.toString());
        assertThat(r.exitCode()).isEqualTo(ExitCodes.FINDINGS);
        assertThat(r.stderr()).contains("tasks[1]: unknown field 'durtion'");

        Files.writeString(bad, "tasks:\n  - {ref: nope, duration: 1d}\n");
        r = NewJvm.librelib("apply", pod.toString(), bad.toString());
        assertThat(r.exitCode()).isEqualTo(ExitCodes.FINDINGS);
        assertThat(r.stderr()).contains("error: tasks[0].ref: unknown task \"nope\"");
        assertThat(Files.readAllBytes(pod)).isEqualTo(lab1);
        assertThat(tmp.resolve("lab1.pod.bak")).doesNotExist();

        r = NewJvm.librelib("apply", pod.toString(), tmp.resolve("missing.yaml").toString());
        assertThat(r.exitCode()).isEqualTo(ExitCodes.ENGINE);
        assertThat(r.stderr()).contains("change set not found");
    }

    @Test
    void dumpWritesASpecThatBuilds(@TempDir Path tmp) throws Exception {
        NewJvm.Result stdout = NewJvm.librelib("dump", COURSEWORK);
        assertThat(stdout.exitCode()).as(stdout.stderr()).isZero();
        assertThat(stdout.stdout()).startsWith("# Spec dumped by librelib from bsms_coursework.pod")
                .contains("# Not carried over:", "project:\n  name: BSMS", "- name: Збір і аналіз вимог до BSMS");
        assertThat(stdout.stderr()).contains("note: Progress", "note: The baseline");

        Path spec = tmp.resolve("cw.yaml");
        NewJvm.Result file = NewJvm.librelib("dump", COURSEWORK, "-o", spec.toString(), "--add-keys");
        assertThat(file.exitCode()).as(file.stderr()).isZero();
        assertThat(file.stdout()).contains("Wrote", "23 tasks, 13 resources");
        assertThat(Files.readString(spec, StandardCharsets.UTF_8)).contains("key: t1", "key: r1", "- r4");

        Path pod = tmp.resolve("cw.pod");
        NewJvm.Result build = NewJvm.librelib("build", spec.toString(), "-o", pod.toString());
        assertThat(build.exitCode()).as(build.stderr()).isZero();
        assertThat(build.stdout()).contains("23 tasks, 2026-10-06 08:00 → 2026-12-21 15:00");
    }

    @Test
    void schemaPrintsBothSchemasAndNeedsNoProjectLibre(@TempDir Path tmp) throws Exception {
        NewJvm.Result spec = NewJvm.librelib("schema");
        assertThat(spec.exitCode()).as(spec.stderr()).isZero();
        assertThat(spec.stdout()).startsWith("{").contains("\"title\" : \"librelib spec\"", "\"TaskSpec\"");

        Path file = tmp.resolve("changes.schema.json");
        NewJvm.Result changes = NewJvm.librelib("schema", "--changes", "-o", file.toString(),
                "--projectlibre", "does-not-exist");
        assertThat(changes.exitCode()).as(changes.stderr()).isZero();
        assertThat(changes.stdout()).contains("Wrote", "JSON Schema of a change set");
        assertThat(Files.readString(file, StandardCharsets.UTF_8)).contains("\"title\" : \"librelib change set\"",
                "\"insert_before\"");
    }
}
