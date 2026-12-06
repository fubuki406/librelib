package librelib.engine;

import librelib.report.Json;
import librelib.report.Snapshot;
import librelib.spec.ChangeSet;
import librelib.spec.SpecException;
import librelib.spec.SpecIO;
import librelib.testing.EngineTest;
import librelib.testing.NewJvm;
import librelib.testing.Snapshots;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@code apply}: change sets on built files, saved and re-opened in a fresh JVM (D8). The lab acceptance is golden
 * equality: Lab 1 + lab2_changes is exactly the Lab 2 file, Lab 2 + lab3_changes exactly the Lab 3 file (D43).
 */
@EngineTest
class ApplyEngineTest {

    @TempDir
    Path tmp;

    private Path build(String spec, String name) throws Exception {
        return Builder.build(SpecIO.read(Path.of(spec))).save(tmp.resolve(name + ".pod"), false);
    }

    /** Applies, saves, checks that the session already showed what the file shows, and re-opens in a new JVM. */
    private Snapshot applyAndReopen(Path pod, String changes, String name) throws Exception {
        PodSession session = PodSession.open(pod);
        ChangeSet c = SpecIO.readChanges(Path.of(changes));
        Applier.Result result = Applier.apply(session, c);
        assertThat(result.warnings()).as("warnings").isEmpty();
        Path out = session.save(tmp.resolve(name + ".pod"), false);
        Snapshot inMemory = Extractor.snapshot(session, Extractor.Sections.ALL);
        Path guiCheck = Path.of("build/gui-check/" + name + ".pod");
        Files.createDirectories(guiCheck.getParent());
        Files.copy(out, guiCheck, StandardCopyOption.REPLACE_EXISTING);
        Snapshot reopened = NewJvm.reopen(out);
        // what apply reports is what the file holds (D48); both kept to diff by hand on failure
        Files.writeString(guiCheck.resolveSibling(name + ".session.json"), Json.write(inMemory));
        Files.writeString(guiCheck.resolveSibling(name + ".file.json"), Json.write(reopened));
        assertThat(Json.write(inMemory)).as("session after apply vs re-opened file").isEqualTo(Json.write(reopened));
        return reopened;
    }

    private static Snapshot.TaskRow task(Snapshot s, String key) {
        return s.tasks().stream().filter(t -> key.equals(t.key())).findFirst().orElseThrow();
    }

    private static Snapshot.ResourceRow resource(Snapshot s, String key) {
        return s.resources().stream().filter(r -> key.equals(r.key())).findFirst().orElseThrow();
    }

    @Test
    void lab1PlusChangesIsLab2() throws Exception {
        Snapshot s = applyAndReopen(build("examples/lab1.yaml", "lab1"), "examples/lab2_changes.yaml",
                "lab2_applied");
        Snapshots.assertMatches("lab2", s);
    }

    @Test
    void lab2PlusChangesIsLab3() throws Exception {
        Snapshot s = applyAndReopen(build("examples/lab2.yaml", "lab2"), "examples/lab3_changes.yaml",
                "lab3_applied");
        Snapshots.assertMatches("lab3", s);
    }

    @Test
    void everyKindOfEdit() throws Exception {
        Snapshot s = applyAndReopen(build("examples/lab3.yaml", "lab3"), "src/test/resources/changes/edits.yaml",
                "edits");
        assertThat(s.project().name()).isEqualTo("BSMS v2");
        assertThat(s.project().manager()).isEqualTo("Інший менеджер");
        assertThat(s.project().taskCount()).isEqualTo(23); // one removed, one added

        // calendar: 14.10 reset, 02.11 added; resources follow it (D48)
        assertThat(s.calendars()).filteredOn(c -> c.name().equals("П'ятиденка")).singleElement()
                .satisfies(c -> assertThat(c.exceptions()).extracting(Snapshot.CalendarException::date)
                        .containsExactly("2026-10-13", "2026-11-02"));
        // 10d of points from Wed 28.10 09:00 skips Mon 02.11
        assertThat(task(s, "points").finish()).isEqualTo("2026-11-12 09:00");

        // resources: two removed (one by name, with its assignment), one changed, one added
        assertThat(s.resources()).extracting(Snapshot.ResourceRow::key).doesNotContain("licenses", "writer")
                .contains("ux").hasSize(12);
        assertThat(resource(s, "qa").standardRate()).isEqualTo("420/h");
        assertThat(resource(s, "ux").calendar()).isEqualTo("П'ятиденка");

        // the summary task renamed by its exact name
        assertThat(s.tasks().get(1).name()).isEqualTo("Аналіз вимог");
        // new units on both assignments of sensors: half the person, two kits
        assertThat(s.assignments()).filteredOn(a -> "sensors".equals(a.taskKey()))
                .extracting(Snapshot.AssignmentRow::resourceKey, Snapshot.AssignmentRow::units)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("ioteng", "50%"),
                        org.assertj.core.groups.Tuple.tuple("kit", "2"));
        assertThat(task(s, "sensors").work()).isEqualTo("38 hours"); // fixed units: the duration grows
        assertThat(task(s, "sensors").cost()).isEqualTo(20900 + 2 * 240000);
        // links cleared, swapped, kept across a move
        assertThat(task(s, "spec").predecessors()).isNull();
        assertThat(task(s, "dashboard").predecessors()).isEqualTo(String.valueOf(task(s, "m2").id()));
        Snapshot.TaskRow datamodel = task(s, "datamodel");
        assertThat(datamodel.id()).isEqualTo(task(s, "points").id() + 1);
        assertThat(datamodel.outline()).startsWith("4."); // start is row 1, so the third phase is 4
        assertThat(datamodel.predecessors()).isEqualTo(String.valueOf(task(s, "arch").id()));
        assertThat(task(s, "points").predecessors()).isEqualTo(task(s, "proto").id() + ";" + datamodel.id());
        // removed task: gone, and so are the links to it
        assertThat(s.tasks()).extracting(Snapshot.TaskRow::key).doesNotContain("review");
        Snapshot.TaskRow docs = task(s, "docs");
        assertThat(docs.duration()).isEqualTo("3 days");
        assertThat(docs.predecessors()).isEqualTo(task(s, "itest").id() + "FF");
        assertThat(docs.resourceNames()).isEqualTo("UX-дизайнер");
        // new task, inserted after itest, linked from finish
        Snapshot.TaskRow training = task(s, "training");
        assertThat(training.id()).isEqualTo(task(s, "itest").id() + 1);
        assertThat(training.resourceNames()).isEqualTo("UX-дизайнер");
        assertThat(task(s, "finish").predecessors()).isEqualTo(training.id() + ";" + docs.id());
        assertThat(s.project().finish()).isEqualTo(task(s, "finish").finish());
    }

    @Test
    void problemsAreReportedBeforeAnythingChanges() throws Exception {
        Path pod = build("examples/lab3.yaml", "lab3");
        PodSession session = PodSession.open(pod);
        ChangeSet c = SpecIO.parseChanges("""
                tasks:
                  - {ref: nope, duration: 1d}
                  - {ref: req, add_assign: [pm]}
                """);
        assertThatThrownBy(() -> Applier.apply(session, c))
                .isInstanceOf(SpecException.class)
                .hasMessageContaining("tasks[0].ref: unknown task \"nope\"");
        // a ProjectLibre rejection (a circular link) carries the path too
        ChangeSet circular = SpecIO.parseChanges("tasks:\n  - {ref: req, add_predecessors: [params]}\n");
        assertThatThrownBy(() -> Applier.apply(PodSession.open(pod), circular))
                .isInstanceOf(SpecException.class)
                .hasMessageContaining("tasks[0]");
    }

    @Test
    void courseWorkCanBeEditedByNameAndRow() throws Exception {
        // the course work has no keys: refs are exact names or #row (D43)
        Path pod = tmp.resolve("cw.pod");
        Files.copy(Path.of("src/test/resources/pods/bsms_coursework.pod"), pod);
        Snapshot s = applyAndReopen(pod, "src/test/resources/changes/coursework_edits.yaml", "coursework_edits");
        assertThat(s.tasks()).extracting(Snapshot.TaskRow::name).contains("Резерв часу")
                .doesNotContain("Підготовка документації та демонстрації");
        assertThat(s.tasks().get(22).name()).isEqualTo("Завершення проєкту");
        assertThat(s.tasks().get(21).name()).isEqualTo("Резерв часу");
        assertThat(s.tasks().get(21).duration()).isEqualTo("2 days");
    }
}
