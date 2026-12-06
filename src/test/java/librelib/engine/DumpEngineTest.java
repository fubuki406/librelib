package librelib.engine;

import librelib.report.Json;
import librelib.report.Snapshot;
import librelib.spec.ProjectSpec;
import librelib.spec.SpecIO;
import librelib.spec.SpecProblem;
import librelib.spec.SpecValidator;
import librelib.spec.SpecWriter;
import librelib.testing.EngineTest;
import librelib.testing.NewJvm;
import librelib.testing.Snapshots;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code dump}: any .pod → spec (inputs only) → {@code build} gives the same plan again. The dumped YAML is parsed
 * back (not the in-memory spec), so the writer is tested too (docs/architecture.md §7.3).
 */
@EngineTest
class DumpEngineTest {

    @TempDir
    Path tmp;

    /** Dumps the file, writes and re-reads the YAML, builds it, saves and re-opens it in a fresh JVM. */
    private Snapshot dumpAndRebuild(Path pod, String name, boolean addKeys, List<String> notes) throws Exception {
        Dumper.Dump dump = Dumper.dump(PodSession.open(pod), addKeys);
        notes.addAll(dump.notes());
        String yaml = SpecWriter.write(dump.spec(), List.of("dumped from " + pod.getFileName()));
        Path specFile = Path.of("build/gui-check/" + name + ".yaml");
        Files.createDirectories(specFile.getParent());
        Files.writeString(specFile, yaml);
        ProjectSpec spec = SpecIO.parse(yaml);
        assertThat(SpecValidator.validate(spec)).as(yaml).noneMatch(SpecProblem::error);
        Path rebuilt = Builder.build(spec).save(tmp.resolve(name + ".pod"), false);
        Files.copy(rebuilt, Path.of("build/gui-check/" + name + ".pod"), StandardCopyOption.REPLACE_EXISTING);
        return NewJvm.reopen(rebuilt);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "lab1, examples/lab1.yaml",
            "lab1_saturday_calendar, examples/lab1_saturday_calendar.yaml",
            "lab2, examples/lab2.yaml",
            "lab3, examples/lab3.yaml"})
    void labFilesRoundTripToTheirGoldenSnapshots(String golden, String source) throws Exception {
        Path pod = Builder.build(SpecIO.read(Path.of(source))).save(tmp.resolve(golden + ".pod"), false);
        List<String> notes = new java.util.ArrayList<>();
        Snapshot s = dumpAndRebuild(pod, golden + "_dumped", false, notes);
        assertThat(notes).as("nothing left out").isEmpty();
        Snapshots.assertMatches(golden, s);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({"options", "links", "link_types", "builtin", "resources", "constraints"})
    void testSpecsRoundTrip(String name) throws Exception {
        Path pod = Builder.build(SpecIO.read(Path.of("src/test/resources/specs/" + name + ".yaml")))
                .save(tmp.resolve(name + ".pod"), false);
        Snapshot original = NewJvm.reopen(pod);
        List<String> notes = new java.util.ArrayList<>();
        Snapshot s = dumpAndRebuild(pod, name + "_dumped", false, notes);
        assertThat(Json.write(s)).isEqualTo(Json.write(original));
    }

    /**
     * The course work (made in the GUI, no keys, with progress and a baseline): the rebuilt plan has the same tasks,
     * links, dates, work and costs. Left out, and said so: progress, the baseline, and the calendar exceptions the XML
     * import shifted, which ProjectLibre counted in two shown durations (D47).
     */
    @Test
    void courseWorkScheduleAndCostsSurvive() throws Exception {
        Path pod = Path.of(CourseWork.FILE);
        Snapshot original = NewJvm.reopen(pod);
        List<String> notes = new java.util.ArrayList<>();
        Snapshot s = dumpAndRebuild(pod, "coursework_dumped", false, notes);

        assertThat(notes).anySatisfy(n -> assertThat(n).startsWith("Progress (% complete, actual dates) on 5 task(s)"))
                .anySatisfy(n -> assertThat(n).startsWith("The baseline (23 task(s))"))
                .anySatisfy(n -> assertThat(n).contains("4 exception(s) that do not start at midnight"))
                .hasSize(3);
        assertThat(s.project().finish()).isEqualTo("2026-12-21 15:00").isEqualTo(original.project().finish());
        assertThat(s.statistics().cost()).isEqualTo(640100).isEqualTo(original.statistics().cost());
        assertThat(s.statistics().work()).isEqualTo(original.statistics().work());
        assertThat(s.project().calendar()).isEqualTo(original.project().calendar());
        assertThat(s.tasks()).hasSameSizeAs(original.tasks());
        for (int i = 0; i < s.tasks().size(); i++) {
            Snapshot.TaskRow a = original.tasks().get(i);
            Snapshot.TaskRow b = s.tasks().get(i);
            String row = "row " + (i + 1) + " (" + a.name() + ")";
            assertThat(b.name()).as(row).isEqualTo(a.name());
            assertThat(b.outline()).as(row).isEqualTo(a.outline());
            assertThat(b.start()).as(row + " start").isEqualTo(a.start());
            assertThat(b.finish()).as(row + " finish").isEqualTo(a.finish());
            assertThat(b.predecessors()).as(row + " predecessors").isEqualTo(a.predecessors());
            assertThat(b.resourceNames()).as(row + " resources").isEqualTo(a.resourceNames());
            assertThat(b.work()).as(row + " work").isEqualTo(a.work());
            assertThat(b.cost()).as(row + " cost").isEqualTo(a.cost());
            assertThat(b.milestone()).as(row).isEqualTo(a.milestone());
            if (i != 1 && i != 4) { // D47: "Визначення вимог" and "Вибір сенсорів" span the shifted exceptions
                assertThat(b.duration()).as(row + " duration").isEqualTo(a.duration());
            }
        }
        assertThat(s.tasks().get(4).duration()).isEqualTo("4.625 days"); // 37 h on the calendar as it reads
        assertThat(Json.write(s.resources())).isEqualTo(Json.write(original.resources()));
        assertThat(Json.write(s.assignments())).isEqualTo(Json.write(original.assignments()));
    }

    @Test
    void addKeysGivesEveryRowAKey() throws Exception {
        List<String> notes = new java.util.ArrayList<>();
        Snapshot s = dumpAndRebuild(Path.of(CourseWork.FILE), "coursework_keys", true, notes);
        assertThat(s.tasks()).extracting(Snapshot.TaskRow::key).startsWith("t1", "t2", "t3").doesNotContainNull();
        assertThat(s.resources()).extracting(Snapshot.ResourceRow::key).startsWith("r1", "r2").doesNotContainNull();
    }

    /** The course work file, read only. */
    private static final class CourseWork {
        static final String FILE = "src/test/resources/pods/bsms_coursework.pod";
    }
}
