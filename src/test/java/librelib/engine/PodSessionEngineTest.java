package librelib.engine;

import com.projectlibre1.pm.task.Task;
import librelib.report.Snapshot;
import librelib.testing.EngineTest;
import librelib.testing.NewJvm;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@EngineTest
class PodSessionEngineTest {

    static final Path COURSEWORK = Path.of("src/test/resources/pods/bsms_coursework.pod");

    @TempDir
    Path tmp;

    /** A small project with a phase, children, a milestone and links (Cyrillic names). */
    private static PodSession sample() throws EngineException {
        PodSession s = PodSession.create("Тестовий проєкт");
        s.setStart(Times.toMillis(LocalDateTime.of(2026, 10, 6, 8, 0)));
        Fields.set(s.project(), "manager", "Кнопов Георгій");
        Task start = s.addTask("Початок проєкту", null);
        Fields.set(start, "duration", "0d");
        Task phase = s.addTask("Визначення вимог", null);
        Task req = s.addTask("Збір вимог", phase);
        Fields.set(req, "duration", "2d");
        Fields.set(req, "predecessors", String.valueOf(start.getId()));
        Task params = s.addTask("Контрольні параметри", phase);
        Fields.set(params, "duration", "4.75d");
        Fields.set(params, "predecessors", req.getId() + "SS+1d");
        Task end = s.addTask("Вимоги затверджено", null);
        Fields.set(end, "duration", "0d");
        Fields.set(end, "predecessors", String.valueOf(params.getId()));
        return s;
    }

    @Test
    void newProjectSurvivesSaveAndReopenInFreshJvm() throws Exception {
        Path file = sample().save(tmp.resolve("sample.pod"), true);
        assertThat(file).exists();
        assertThat(tmp.resolve("sample.pod.bak")).doesNotExist();

        Snapshot s = NewJvm.reopen(file);
        assertThat(s.project().name()).isEqualTo("Тестовий проєкт");
        assertThat(s.project().manager()).isEqualTo("Кнопов Георгій");
        // All rows present: the blank-void-rows bug made later tasks invisible after re-open.
        assertThat(s.project().taskCount()).isEqualTo(5);
        assertThat(s.tasks()).extracting(Snapshot.TaskRow::name).containsExactly(
                "Початок проєкту", "Визначення вимог", "Збір вимог", "Контрольні параметри", "Вимоги затверджено");
        assertThat(s.tasks()).extracting(Snapshot.TaskRow::level).containsExactly(0, 0, 1, 1, 0);
        assertThat(s.tasks().get(1).summary()).isTrue();
        assertThat(s.tasks().get(0).milestone()).isTrue();
        // req: Tue 06.10 08:00 – Wed 07.10 17:00; params starts 1d after req's start (SS+1d): Wed 07.10 08:00,
        // 4.75d = 38h → Tue 13.10 15:00.
        assertThat(s.tasks().get(2).finish()).isEqualTo("2026-10-07 17:00");
        assertThat(s.tasks().get(3).start()).isEqualTo("2026-10-07 08:00");
        assertThat(s.tasks().get(3).finish()).isEqualTo("2026-10-13 15:00");
        assertThat(s.project().finish()).isEqualTo("2026-10-13 15:00");

        // Kept for the manual GUI check each milestone requires (docs/working-rules.md).
        Path guiCheck = Path.of("build/gui-check/m0-sample.pod");
        Files.createDirectories(guiCheck.getParent());
        Files.copy(file, guiCheck, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    @Test
    void overwritingKeepsBackup() throws Exception {
        Path file = tmp.resolve("p.pod");
        PodSession.create("first").save(file, true);
        sample().save(file, true);
        assertThat(file.resolveSibling("p.pod.bak")).exists();
        assertThat(PodSession.open(file.resolveSibling("p.pod.bak")).name()).isEqualTo("first");
        assertThat(PodSession.open(file).name()).isEqualTo("Тестовий проєкт");
        try (var files = Files.list(tmp)) {
            assertThat(files.map(p -> p.getFileName().toString())).containsExactlyInAnyOrder("p.pod", "p.pod.bak");
        }
    }

    @Test
    void readsCourseWorkFile() throws Exception {
        PodSession s = PodSession.open(COURSEWORK);
        Snapshot summary = Extractor.snapshot(s, Extractor.Sections.ALL);
        assertThat(summary.project().name()).isEqualTo("BSMS");
        assertThat(summary.project().taskCount()).isEqualTo(23);
        assertThat(summary.project().resourceCount()).isEqualTo(13);
        assertThat(summary.project().start()).isEqualTo("2026-10-06 08:00");
        assertThat(summary.project().finish()).isEqualTo("2026-12-21 15:00");
        assertThat(summary.tasks().get(0).name()).isEqualTo("Початок проєкту");
        assertThat(summary.tasks().get(1).summary()).isTrue();
        // Project > Statistics, as the GUI shows it for this file
        Snapshot.Statistics st = summary.statistics();
        assertThat(st.baselineFinish()).isEqualTo("2026-12-18 15:00");
        assertThat(st.cost()).isEqualTo(640100);
        assertThat(st.baselineCost()).isEqualTo(496340);
        assertThat(st.actualCost()).isEqualTo(160650);
        assertThat(st.work()).isEqualTo("662 hours");
        // The project calendar went through ProjectLibre's time-zone-shifted XML import: off-midnight leftovers.
        Snapshot.CalendarInfo cal = summary.calendars().get(0);
        assertThat(cal.name()).isEqualTo("Пятидневка[Imported]");
        assertThat(cal.usedBy()).containsExactly("project");
        assertThat(cal.exceptions()).filteredOn(x -> Boolean.TRUE.equals(x.artifact())).hasSize(4);
        assertThat(summary.calendars()).extracting(Snapshot.CalendarInfo::usedBy)
                .anySatisfy(u -> assertThat(u).contains("resource Менеджер проєкту"));
    }

    @Test
    void courseWorkRoundTripsThroughSave() throws Exception {
        Path copy = PodSession.open(COURSEWORK).save(tmp.resolve("copy.pod"), true);
        Snapshot original = Extractor.snapshot(PodSession.open(COURSEWORK), Extractor.Sections.ALL);
        Snapshot reopened = NewJvm.reopen(copy);
        assertThat(reopened.project().taskCount()).isEqualTo(23);
        assertThat(reopened.tasks()).isEqualTo(original.tasks());
        assertThat(reopened.statistics()).isEqualTo(original.statistics());
        assertThat(reopened.calendars()).isEqualTo(original.calendars());
        assertThat(reopened.project()).isEqualTo(original.project());
    }

    @Test
    void rejectsFilesThatAreNotNativePods() throws Exception {
        Path xml = Files.writeString(tmp.resolve("a.pod"), "<?xml version=\"1.0\"?><Project/>");
        assertThatThrownBy(() -> PodSession.open(xml)).isInstanceOf(EngineException.class)
                .hasMessageContaining("MS Project XML");
        Path junk = Files.writeString(tmp.resolve("b.pod"), "hello");
        assertThatThrownBy(() -> PodSession.open(junk)).hasMessageContaining("not a ProjectLibre .pod");
        Path truncated = tmp.resolve("c.pod");
        Files.write(truncated, java.util.Arrays.copyOf(Files.readAllBytes(COURSEWORK), 4000));
        assertThatThrownBy(() -> PodSession.open(truncated)).hasMessageContaining("unreadable ProjectLibre data");
        assertThatThrownBy(() -> PodSession.open(tmp.resolve("missing.pod"))).hasMessageContaining("not found");
    }
}
