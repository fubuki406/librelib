package librelib.engine;

import com.projectlibre1.pm.calendar.WorkingCalendar;
import librelib.report.Checks;
import librelib.report.Snapshot;
import librelib.spec.CalendarSpec;
import librelib.spec.ProjectSpec;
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
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Builds specs, saves them and re-opens the files in a fresh JVM (docs/decisions.md D8). */
@EngineTest
class BuilderEngineTest {

    @TempDir
    Path tmp;

    private Snapshot buildAndReopen(ProjectSpec spec, String name) throws Exception {
        Path file = Builder.build(spec).save(tmp.resolve(name + ".pod"), false);
        // kept to open by hand when needed (the GUI check itself is GuiMatchTest)
        Path guiCheck = Path.of("build/gui-check/" + name + ".pod");
        Files.createDirectories(guiCheck.getParent());
        Files.copy(file, guiCheck, StandardCopyOption.REPLACE_EXISTING);
        return NewJvm.reopen(file);
    }

    private static Snapshot.TaskRow task(Snapshot s, String key) {
        return s.tasks().stream().filter(t -> key.equals(t.key())).findFirst().orElseThrow();
    }

    @Test
    void lab1Example() throws Exception {
        Snapshot s = buildAndReopen(SpecIO.read(Path.of("examples/lab1.yaml")), "lab1");
        Snapshots.assertMatches("lab1", s);

        assertThat(s.project().name()).isEqualTo("BSMS");
        assertThat(s.project().calendar()).isEqualTo("Standard");
        assertThat(s.project().taskCount()).isEqualTo(19);
        assertThat(s.tasks()).filteredOn(Snapshot.TaskRow::milestone).extracting(Snapshot.TaskRow::key)
                .containsExactly("start", "m1", "m2", "finish");
        assertThat(s.tasks()).filteredOn(Snapshot.TaskRow::estimated).extracting(Snapshot.TaskRow::key)
                .containsExactly("arch", "proto", "datamodel", "review");
        // Keys survive in Text30 (D15).
        assertThat(s.tasks()).allMatch(t -> t.key() != null);
        // 4.75d = 38 h from Tue 06.10 08:00: four full days, then Mon 12.10 until 15:00.
        assertThat(task(s, "sensors").finish()).isEqualTo("2026-10-12 15:00");
        // 10d = 80 h, skipping the holiday 14.10 and losing one hour on the short day 13.10.
        assertThat(task(s, "points").finish()).isEqualTo("2026-10-21 09:00");
        assertThat(task(s, "points").notes()).startsWith("Вісім контрольних точок");
        assertThat(s.calendars()).singleElement().satisfies(c -> {
            assertThat(c.usedBy()).containsExactly("project");
            assertThat(c.exceptions()).extracting(Snapshot.CalendarException::date)
                    .containsExactly("2026-10-13", "2026-10-14");
            assertThat(c.exceptions().get(0).hours()).containsExactly("08:00-12:00", "13:00-16:00");
            assertThat(c.exceptions().get(1).working()).isFalse();
        });
    }

    @Test
    void saturdayMorningCalendar() throws Exception {
        Snapshot s = buildAndReopen(SpecIO.read(Path.of("examples/lab1_saturday_calendar.yaml")), "saturday");
        Snapshots.assertMatches("lab1_saturday_calendar", s);

        assertThat(s.project().calendar()).isEqualTo("Шестиденка");
        Snapshot.CalendarInfo cal = s.calendars().get(0);
        assertThat(cal.name()).isEqualTo("Шестиденка");
        assertThat(cal.week().get("sat")).containsExactly("08:00-12:00");
        assertThat(cal.week().get("sun")).isEmpty();
        assertThat(cal.exceptions()).extracting(Snapshot.CalendarException::date)
                .containsExactly("2026-10-14", "2026-12-29", "2026-12-30", "2026-12-31", "2027-01-01", "2027-01-02");
        // 2d = 16 h from Fri 09.10 08:00: Fri 8 h + Sat 08-12 + Mon 08-12. With Standard it would end Mon 17:00.
        assertThat(task(s, "a").finish()).isEqualTo("2026-10-12 13:00");
        // 12 h: Mon 13-17 + Tue 8 h.
        assertThat(task(s, "b").finish()).isEqualTo("2026-10-13 17:00");
        assertThat(task(s, "end").milestone()).isTrue();
        assertThat(task(s, "end").start()).isEqualTo("2026-10-13 17:00");
    }

    @Test
    void calendarOptionsAreSavedPerFile() throws Exception {
        Snapshot s = buildAndReopen(SpecIO.read(Path.of("src/test/resources/specs/options.yaml")), "options");
        assertThat(s.project().hoursPerDay()).isEqualTo(7);
        assertThat(s.project().hoursPerWeek()).isEqualTo(35);
        assertThat(s.project().daysPerMonth()).isEqualTo(21);
        // A fresh JVM shows "2 days" only if it read 7 h/day from the file (with 8 h/day: 1.75 days).
        assertThat(task(s, "t").duration()).isEqualTo("2 days");
        assertThat(task(s, "t").finish()).isEqualTo("2026-10-06 17:00");
        assertThat(task(s, "w").duration()).isEqualTo("5 days");
        assertThat(task(s, "w").finish()).isEqualTo("2026-10-09 17:00");
    }

    @Test
    void outlineLinksAndTaskFields() throws Exception {
        Snapshot s = buildAndReopen(SpecIO.read(Path.of("src/test/resources/specs/links.yaml")), "links");
        assertThat(s.tasks()).extracting(Snapshot.TaskRow::outline)
                .containsExactly("1", "2", "2.1", "2.2", "2.3", "3", "4", "5");
        assertThat(s.tasks()).extracting(Snapshot.TaskRow::level).containsExactly(0, 0, 1, 1, 1, 0, 0, 0);
        Snapshot.TaskRow phase = s.tasks().get(1);
        assertThat(phase.summary()).isTrue();
        assertThat(phase.wbs()).isEqualTo("2");
        assertThat(phase.start()).isEqualTo("2026-10-06 08:00");
        assertThat(phase.finish()).isEqualTo("2026-10-08 17:00");
        assertThat(task(s, "b").start()).isEqualTo("2026-10-06 08:00");
        assertThat(task(s, "b").predecessors()).isEqualTo("1SS+1 day");
        assertThat(task(s, "c").start()).isEqualTo("2026-10-07 08:00");
        assertThat(task(s, "c").notes()).isEqualTo("line 1\nline 2");
        assertThat(task(s, "d").finish()).isEqualTo(task(s, "c").finish());
        assertThat(task(s, "d").predecessors()).isEqualTo("4FF");
        assertThat(task(s, "m").duration()).isEqualTo("0 days");
        assertThat(task(s, "m").start()).isEqualTo("2026-10-08 17:00");
        assertThat(task(s, "m").predecessors()).isEqualTo("3;5");
        assertThat(task(s, "mm").milestone()).isTrue();
        assertThat(task(s, "mm").duration()).isEqualTo("1 day");
        assertThat(task(s, "e").estimated()).isTrue();
        assertThat(task(s, "e").duration()).isEqualTo("2 days?");
    }

    @Test
    void circularLinksAreSpecErrors() throws Exception {
        ProjectSpec spec = SpecIO.parse("""
                project: {name: Circular, start: 2026-10-05}
                tasks:
                  - {key: a, name: A, after: [b]}
                  - {key: b, name: B, after: [a]}
                """);
        assertThatThrownBy(() -> Builder.build(spec)).isInstanceOf(SpecException.class)
                .hasMessageContaining("tasks[1].after").hasMessageContaining("circular");
    }

    @Test
    void projectsInOneJvmDoNotShareCalendars() throws Exception {
        PodSession first = Builder.build(SpecIO.parse("""
                project: {name: First, start: 2026-10-05}
                calendar:
                  hours_per_day: 6
                  week: {sat: ["08:00-12:00"]}
                  exceptions: [{date: 2026-10-07, working: false}]
                calendars: [{name: Shared name, week: {sun: ["10:00-12:00"]}}]
                """));
        PodSession second = Builder.build(SpecIO.parse("""
                project: {name: Second, start: 2026-10-05}
                calendars: [{name: Shared name}]
                calendar: {name: Shared name}
                tasks: [{key: t, name: T, duration: 1d}]
                """));
        Snapshot s2 = Extractor.snapshot(second, Extractor.Sections.ALL);
        assertThat(s2.project().hoursPerDay()).isEqualTo(8);
        assertThat(s2.calendars().get(0).week().get("sat")).isEmpty();
        assertThat(s2.calendars().get(0).week().get("sun")).isEmpty();
        assertThat(s2.calendars().get(0).exceptions()).isEmpty();
        assertThat(s2.tasks().get(0).duration()).isEqualTo("1 day");

        WorkingCalendar standard = Calendars.builtin("Standard");
        assertThat(Calendars.week(standard).get("sat")).isEmpty();
        assertThat(Calendars.exceptions(standard)).isEmpty();

        Snapshot s1 = Extractor.snapshot(first, Extractor.Sections.ALL);
        assertThat(s1.project().hoursPerDay()).isEqualTo(6);
        assertThat(s1.calendars().get(0).week().get("sat")).containsExactly("08:00-12:00");
    }

    @Test
    void builtInCalendarsAndUnusedCalendars() throws Exception {
        Snapshot s = buildAndReopen(SpecIO.read(Path.of("src/test/resources/specs/builtin.yaml")), "builtin");
        assertThat(s.calendars()).extracting(Snapshot.CalendarInfo::name).containsExactly("Цілодобовий");
        Map<String, List<String>> week = s.calendars().get(0).week();
        assertThat(week.values()).allSatisfy(h -> assertThat(h).containsExactly("00:00-24:00"));
        assertThat(s.calendars().get(0).exceptions().get(0).hours()).containsExactly("00:00-12:00");
        // 2d = 16 h of round-the-clock time
        assertThat(task(s, "t").finish()).isEqualTo("2026-10-05 16:00");
    }

    // ---------------------------------------------------------------- M2: links and phases

    @Test
    void lab2Example() throws Exception {
        Snapshot s = buildAndReopen(SpecIO.read(Path.of("examples/lab2.yaml")), "lab2");
        Snapshots.assertMatches("lab2", s);

        assertThat(s.project().taskCount()).isEqualTo(23);
        assertThat(s.tasks()).filteredOn(Snapshot.TaskRow::summary).extracting(Snapshot.TaskRow::name)
                .containsExactly("Визначення вимог", "Проєктування BSMS", "Розгортання пілотної інфраструктури",
                        "Реалізація та тестування");
        // FS with a lead: 1 day before params finishes (Mon 12.10 17:00).
        assertThat(task(s, "sensors").predecessors()).isEqualTo("4FS-1 day");
        assertThat(task(s, "sensors").start()).isEqualTo("2026-10-12 08:00");
        // 38 h: Mon 8 h, the short Tue 13.10 7 h, Wed 14.10 off, Thu, Fri, then Mon 19.10 until 16:00.
        assertThat(task(s, "sensors").finish()).isEqualTo("2026-10-19 16:00");
        // SS+2d: two working days after arch starts (Fri 23.10 16:00).
        assertThat(task(s, "proto").predecessors()).isEqualTo("9SS+2 days");
        assertThat(task(s, "proto").start()).isEqualTo("2026-10-27 16:00");
        // FF: storage finishes with gateway; it starts 2.5 days (20 h) earlier.
        assertThat(task(s, "storage").predecessors()).isEqualTo("14FF");
        assertThat(task(s, "storage").finish()).isEqualTo(task(s, "gateway").finish());
        assertThat(task(s, "storage").start()).isEqualTo("2026-11-20 11:00");
        // successors are listed with the link type, as in the GUI's Successors column
        assertThat(task(s, "arch").successors()).isEqualTo("10SS+2 days;11");
        assertThat(task(s, "review").successors()).isEqualTo("22FF;23");
        // a phase spans its sub-tasks
        Snapshot.TaskRow phase = s.tasks().get(1);
        assertThat(phase.start()).isEqualTo(task(s, "req").start());
        assertThat(phase.finish()).isEqualTo(task(s, "m1").finish());
        assertThat(task(s, "finish").finish()).isEqualTo(s.project().finish()).isEqualTo("2026-12-21 16:00");
        // what Lab 2 asks for: every milestone linked, nothing dangling
        assertThat(Checks.run(s).findings()).isEmpty();
    }

    /**
     * The plan's M2 acceptance: for the same inputs, the Lab 2 example gives the course work's dates. The course work
     * file is past Lab 5 (progress, a paused task), so its plan is compared with its baseline, saved before tracking.
     * Its tasks were scheduled on their resources' calendars (Lab 3), which have no exceptions: so the same inputs are
     * the Lab 2 example without the Lab 1 short day and holiday.
     */
    /** Row of "Проєктування протоколу передавання даних" in the course work. */
    private static final int PROTO_ROW = 10;

    @Test
    void lab2ReproducesCourseWorkSchedule() throws Exception {
        PodSession coursework = PodSession.open(Path.of("src/test/resources/pods/bsms_coursework.pod"));
        List<String> baseline = coursework.tasks().stream()
                .map(t -> Times.format(Fields.date(t, "baselineStart")) + " → "
                        + Times.format(Fields.date(t, "baselineFinish")))
                .toList();
        Snapshot cw = Extractor.snapshot(coursework, Extractor.Sections.ALL);

        ProjectSpec lab2 = SpecIO.read(Path.of("examples/lab2.yaml"));
        CalendarSpec c = lab2.calendar();
        CalendarSpec noExceptions = new CalendarSpec(c.name(), c.hoursPerDay(), c.hoursPerWeek(), c.daysPerMonth(),
                c.week(), List.of());
        ProjectSpec sameInputs = new ProjectSpec(lab2.project(), noExceptions, lab2.calendars(), lab2.resources(), lab2.tasks(), null);
        Snapshot s = buildAndReopen(sameInputs, "lab2_coursework_inputs");

        assertThat(s.tasks()).hasSameSizeAs(cw.tasks());
        for (int i = 0; i < s.tasks().size(); i++) {
            Snapshot.TaskRow mine = s.tasks().get(i);
            Snapshot.TaskRow theirs = cw.tasks().get(i);
            String row = "row " + (i + 1) + " (" + theirs.name() + ")";
            assertThat(mine.name()).as(row).isEqualTo(theirs.name());
            assertThat(mine.level()).as(row + " level").isEqualTo(theirs.level());
            assertThat(mine.summary()).as(row + " summary").isEqualTo(theirs.summary());
            assertThat(mine.milestone()).as(row + " milestone").isEqualTo(theirs.milestone());
            assertThat(mine.predecessors()).as(row + " predecessors").isEqualTo(theirs.predecessors());
            assertThat(mine.successors()).as(row + " successors").isEqualTo(theirs.successors());
            if (i == PROTO_ROW - 1) {
                continue; // see below
            }
            assertThat(mine.start() + " → " + mine.finish()).as(row + " dates vs the course work baseline")
                    .isEqualTo(baseline.get(i));
        }
        // One baseline row disagrees with the rest of the file. Row 10 (6 days of 8 h) has the baseline 26.10 15:00 →
        // 04.11 15:00, which only fits if Fri 30.10 is a day off; but row 9's baseline and the course work's current
        // schedule both work on 30.10 (current row 10: 27.10 15:00 → 04.11 15:00, the same 6 days). That baseline row
        // was saved under another calendar state. With 30.10 working, the same start gives 03.11 15:00.
        assertThat(baseline.get(PROTO_ROW - 1)).isEqualTo("2026-10-26 15:00 → 2026-11-04 15:00");
        assertThat(cw.tasks().get(PROTO_ROW - 1).start() + " → " + cw.tasks().get(PROTO_ROW - 1).finish())
                .isEqualTo("2026-10-27 15:00 → 2026-11-04 15:00");
        assertThat(task(s, "proto").finish()).isEqualTo("2026-11-03 15:00");
        // Nothing depends on that finish alone: row 13 waits for row 11 (09.11), so every later date matches.

        // the three links named in the plan
        assertThat(task(s, "sensors").start()).isEqualTo("2026-10-12 08:00");   // 4FS-1d
        assertThat(task(s, "proto").start()).isEqualTo("2026-10-26 15:00");     // 9SS+2d
        assertThat(task(s, "storage").start()).isEqualTo("2026-11-19 10:00");   // 14FF
        assertThat(s.project().finish()).isEqualTo(cw.statistics().baselineFinish()).isEqualTo("2026-12-18 15:00");
    }

    @Test
    void linkTypesLagsAndPhases() throws Exception {
        Snapshot s = buildAndReopen(SpecIO.read(Path.of("src/test/resources/specs/link_types.yaml")), "link_types");
        assertThat(s.tasks()).extracting(Snapshot.TaskRow::outline)
                .containsExactly("1", "2", "3", "3.1", "3.1.1", "3.1.2", "3.2", "3.3", "4", "5", "6", "7");
        // a link on a phase moves its sub-tasks: A ends Thu 08.10, +1 day (Fri) → Mon 12.10
        assertThat(task(s, "outer").predecessors()).isEqualTo("2FS+1 day");
        assertThat(task(s, "outer").start()).isEqualTo("2026-10-12 08:00");
        assertThat(task(s, "b").start()).isEqualTo("2026-10-12 08:00");
        assertThat(task(s, "b").predecessors()).isNull();
        // a lag as a share of the predecessor's duration: 50 % of 2 days
        assertThat(task(s, "c").predecessors()).isEqualTo("5SS+50%");
        assertThat(task(s, "c").start()).isEqualTo("2026-10-13 08:00");
        // linked after a whole (nested) phase
        assertThat(task(s, "inner").finish()).isEqualTo("2026-10-13 17:00");
        assertThat(task(s, "d").start()).isEqualTo("2026-10-14 08:00");
        assertThat(task(s, "inner").successors()).isEqualTo("7");
        // after the outer phase plus 2 hours; 16 h then run to Mon 19.10 10:00
        assertThat(task(s, "e").predecessors()).isEqualTo("3FS+2 hours");
        assertThat(task(s, "e").start()).isEqualTo("2026-10-15 10:00");
        assertThat(task(s, "e").finish()).isEqualTo("2026-10-19 10:00");
        // SF: F finishes when E starts
        assertThat(task(s, "f").predecessors()).isEqualTo("9SF");
        assertThat(task(s, "f").finish()).isEqualTo(task(s, "e").start());
        assertThat(task(s, "f").start()).isEqualTo("2026-10-14 10:00");
        // a week of lag is 40 h = 5 working days
        assertThat(task(s, "g").predecessors()).isEqualTo("2FS+1 week");
        assertThat(task(s, "g").start()).isEqualTo("2026-10-16 08:00");
        assertThat(task(s, "a").successors()).isEqualTo("3FS+1 day;11FS+1 week");
        assertThat(task(s, "finish").start()).isEqualTo("2026-10-19 10:00");
    }

    // ---------------------------------------------------------------- M4: resources and assignments

    private static Snapshot.ResourceRow resource(Snapshot s, String key) {
        return s.resources().stream().filter(r -> key.equals(r.key())).findFirst().orElseThrow();
    }

    @Test
    void lab3Example() throws Exception {
        Snapshot s = buildAndReopen(SpecIO.read(Path.of("examples/lab3.yaml")), "lab3");
        Snapshots.assertMatches("lab3", s);

        assertThat(s.project().resourceCount()).isEqualTo(13);
        assertThat(s.resources()).filteredOn(r -> r.type().equals("material")).extracting(Snapshot.ResourceRow::name)
                .containsExactly("Комплект датчиків", "Серверний хостинг", "Ліцензії ПЗ");
        Snapshot.ResourceRow pm = resource(s, "pm");
        assertThat(pm.standardRate()).isEqualTo("550/h");
        assertThat(pm.overtimeRate()).isEqualTo("825/h");
        assertThat(pm.maxUnits()).isEqualTo("100%");
        assertThat(pm.initials()).isEqualTo("М"); // ProjectLibre's default: the first letter
        assertThat(pm.group()).isEqualTo("Управління");
        assertThat(pm.accrueAt()).isEqualTo("prorated");
        assertThat(pm.calendar()).isEqualTo("П'ятиденка"); // the project calendar (D40)
        assertThat(resource(s, "kit").costPerUse()).isEqualTo(240000);
        assertThat(resource(s, "kit").maxUnits()).isNull();
        // assigning keeps durations, so the dates are exactly those of Lab 2
        Snapshot lab2 = Extractor.snapshot(Builder.build(SpecIO.read(Path.of("examples/lab2.yaml"))),
                Extractor.Sections.ALL);
        assertThat(s.tasks()).extracting(t -> t.start() + " → " + t.finish())
                .containsExactlyElementsOf(lab2.tasks().stream().map(t -> t.start() + " → " + t.finish()).toList());
        // the plan's acceptance values
        assertThat(task(s, "req").cost()).isEqualTo(16480);       // 16 h × 550 + 16 h × 480
        assertThat(task(s, "req").work()).isEqualTo("32 hours");
        assertThat(task(s, "req").resourceNames()).isEqualTo("Менеджер проєкту;Бізнес-аналітик");
        assertThat(task(s, "arch").cost()).isEqualTo(36400);      // 56 h × 650
        assertThat(task(s, "sensors").cost()).isEqualTo(260900);  // 38 h × 550 + one sensor kit
        assertThat(s.assignments()).filteredOn(a -> a.resourceKey().equals("kit")).singleElement()
                .satisfies(a -> assertThat(a.units()).isEqualTo("1"));
        // one calendar for the project and all resources
        assertThat(s.calendars()).singleElement().satisfies(c -> {
            assertThat(c.name()).isEqualTo("П'ятиденка");
            assertThat(c.usedBy()).hasSize(14).first().isEqualTo("project");
            assertThat(c.exceptions()).extracting(Snapshot.CalendarException::date)
                    .containsExactly("2026-10-13", "2026-10-14");
        });
        assertThat(s.statistics().cost()).isEqualTo(635700);
        assertThat(Checks.run(s).findings()).isEmpty();
    }

    /**
     * The plan's M4 acceptance: with the course work's rates and assignments, its task costs and work come out the same.
     * One row needs its baseline: Lab 5 extended row 5 (sensors) from 38 h to 46 h after the baseline was saved.
     */
    @Test
    void lab3ReproducesCourseWorkCosts() throws Exception {
        PodSession coursework = PodSession.open(Path.of("src/test/resources/pods/bsms_coursework.pod"));
        Snapshot cw = Extractor.snapshot(coursework, Extractor.Sections.ALL);
        Snapshot s = Extractor.snapshot(Builder.build(SpecIO.read(Path.of("examples/lab3.yaml"))),
                Extractor.Sections.ALL);

        assertThat(s.tasks()).hasSameSizeAs(cw.tasks());
        for (int i = 0; i < s.tasks().size(); i++) {
            Snapshot.TaskRow mine = s.tasks().get(i);
            Snapshot.TaskRow theirs = cw.tasks().get(i);
            String row = "row " + mine.id() + " (" + theirs.name() + ")";
            if (mine.id() == SENSORS_ROW) {
                continue; // below
            }
            assertThat(mine.cost()).as(row + " cost").isEqualTo(theirs.cost());
            assertThat(mine.work()).as(row + " work").isEqualTo(theirs.work());
            assertThat(mine.resourceNames()).as(row + " resources").isEqualTo(theirs.resourceNames());
        }
        Snapshot.TaskRow sensors = task(s, "sensors");
        Snapshot.TaskRow cwSensors = cw.tasks().get(SENSORS_ROW - 1);
        assertThat(sensors.cost()).isEqualTo(Fields.number(coursework.tasks().get(SENSORS_ROW - 1), "baselineCost"))
                .isEqualTo(260900);
        assertThat(cwSensors.cost()).isEqualTo(265300); // + 8 h × 550 in Lab 5
        assertThat(cwSensors.work()).isEqualTo("46 hours");
        assertThat(sensors.work()).isEqualTo("38 hours");

        // the resource sheet: same names, types, rates and costs per use, in the same order
        assertThat(s.resources()).extracting(r -> r.name() + " | " + r.type() + " | " + r.standardRate() + " | "
                        + r.overtimeRate() + " | " + r.costPerUse() + " | " + r.maxUnits() + " | " + r.accrueAt())
                .containsExactlyElementsOf(cw.resources().stream().map(r -> r.name() + " | " + r.type() + " | "
                        + r.standardRate() + " | " + r.overtimeRate() + " | " + r.costPerUse() + " | " + r.maxUnits()
                        + " | " + r.accrueAt()).toList());
        // resource totals: only Інженер IoT differs, by the same 8 h
        for (int i = 0; i < s.resources().size(); i++) {
            Snapshot.ResourceRow mine = s.resources().get(i);
            double extra = mine.key().equals("ioteng") ? 8 * 550 : 0;
            assertThat(mine.cost() + extra).as(mine.name()).isEqualTo(cw.resources().get(i).cost());
        }
        assertThat(s.statistics().cost() + 8 * 550).isEqualTo(cw.statistics().cost()).isEqualTo(640100);
    }

    /** Row of "Вибір сенсорів для контрольних точок" in the course work. */
    private static final int SENSORS_ROW = 5;

    @Test
    void resourceFieldsAndAssignments() throws Exception {
        Snapshot s = buildAndReopen(SpecIO.read(Path.of("src/test/resources/specs/resources.yaml")), "resources");

        Snapshot.ResourceRow pm = resource(s, "pm");
        assertThat(pm.initials()).isEqualTo("МП");
        assertThat(pm.group()).isEqualTo("Управління");
        assertThat(pm.email()).isEqualTo("pm@example.com");
        assertThat(pm.maxUnits()).isEqualTo("50%");
        assertThat(pm.standardRate()).isEqualTo("4400/d");
        assertThat(pm.overtimeRate()).isEqualTo("825/h");
        assertThat(pm.costPerUse()).isEqualTo(100);
        assertThat(pm.accrueAt()).isEqualTo("end");
        assertThat(pm.notes()).isEqualTo("Працює півставки");
        assertThat(resource(s, "dev").standardRate()).isEqualTo("600/h"); // a bare number is per hour
        assertThat(resource(s, "dev").accrueAt()).isEqualTo("start");
        Snapshot.ResourceRow kit = resource(s, "kit");
        assertThat(kit.type()).isEqualTo("material");
        assertThat(kit.materialLabel()).isEqualTo("шт.");
        assertThat(kit.standardRate()).isEqualTo("1200");
        assertThat(resource(s, "night").calendar()).isEqualTo("Night Shift");
        assertThat(resource(s, "eve").calendar()).isEqualTo("Вечірня зміна");
        assertThat(resource(s, "idle").work()).isEqualTo("0 hours");

        // 50 % on a fixed-duration task: the duration stays, the work halves
        Snapshot.TaskRow a = task(s, "a");
        assertThat(a.type()).isEqualTo("fixed_duration");
        assertThat(a.effortDriven()).isFalse();
        assertThat(a.duration()).isEqualTo("2 days");
        assertThat(a.work()).isEqualTo("8 hours");
        assertThat(a.resourceNames()).isEqualTo("Розробник[50%]");
        assertThat(a.cost()).isEqualTo(4800);
        // two people assigned together keep the duration (the dialog's rule); 4400/d = 550/h; + cost per use
        Snapshot.TaskRow b = task(s, "b");
        assertThat(b.type()).isEqualTo("fixed_units");
        assertThat(b.effortDriven()).isTrue();
        assertThat(b.duration()).isEqualTo("2 days");
        assertThat(b.work()).isEqualTo("32 hours");
        assertThat(b.cost()).isEqualTo(16 * 550 + 100 + 16 * 600);
        // material: 3 units at 1200 each; ProjectLibre charges the cost per use for every unit (3 × 300);
        // plus the task's fixed cost
        Snapshot.TaskRow c = task(s, "c");
        assertThat(c.resourceNames()).isEqualTo("Датчик[3 шт.]");
        assertThat(c.cost()).isEqualTo(3 * 1200 + 3 * 300 + 1000);
        assertThat(c.fixedCost()).isEqualTo(1000);
        assertThat(c.fixedCostAccrual()).isEqualTo("start");
        assertThat(s.assignments()).filteredOn(x -> x.taskKey().equals("c")).singleElement()
                .satisfies(x -> assertThat(x.units()).isEqualTo("3 шт."));
        // Resource calendars: work follows the resource's calendar. After "a" (Tue 17:00) the task starts at the
        // project calendar's next working moment, Wed 08:00 (ProjectLibre's rule), then the evening engineer works
        // Wed 13-17 and 18-22.
        assertThat(task(s, "e").start()).isEqualTo("2026-10-07 08:00");
        assertThat(task(s, "e").finish()).isEqualTo("2026-10-07 22:00");
        // The night operator works Wed 23-24 and Thu 00-03, 04-08: 8 h ending Thu 08:00, shown as the next working
        // moment of the night shift, Thu 23:00 (an end on an interval boundary, docs/research/feasibility.md §4).
        assertThat(task(s, "d").finish()).isEqualTo("2026-10-08 23:00");
        assertThat(task(s, "d").cost()).isEqualTo(8 * 500);
        // fixed work: the first assignment keeps the duration, so 2 days at 200 % = 32 h
        Snapshot.TaskRow f = task(s, "f");
        assertThat(f.type()).isEqualTo("fixed_work");
        assertThat(f.work()).isEqualTo("32 hours");
        assertThat(f.duration()).isEqualTo("2 days");
        assertThat(task(s, "m").resourceNames()).isNull();
        // the calendars: project and the resources on Standard listed once, plus the two resource calendars
        assertThat(s.calendars()).extracting(Snapshot.CalendarInfo::name)
                .containsExactly("Standard", "Night Shift", "Вечірня зміна");
        assertThat(s.calendars().get(0).usedBy()).containsExactly("project", "resource Менеджер",
                "resource Розробник", "resource Датчик", "resource Резерв");
    }

    @Test
    void assignmentsAddedAfterwardsFollowTheTaskType() throws Exception {
        // ProjectLibre's own rule once a task has a work resource: adding a second one to an effort-driven
        // fixed-units task shortens it. librelib adds all of a spec's assignments at once, so this needs the API.
        PodSession session = Builder.build(SpecIO.parse("""
                project: {name: P, start: 2026-10-05}
                resources: [{key: a, name: A}, {key: b, name: B}]
                tasks: [{key: t, name: T, duration: 4d, assign: a}]
                """));
        com.projectlibre1.pm.task.NormalTask t = (com.projectlibre1.pm.task.NormalTask) session.tasks().get(0);
        Resources.assign(t, List.of(new Resources.Unit(session.resources().get(1), 1)));
        session.recalculate();
        Snapshot.TaskRow row = Extractor.snapshot(session, Extractor.Sections.ALL).tasks().get(0);
        assertThat(row.duration()).isEqualTo("2 days");
        assertThat(row.work()).isEqualTo("32 hours");
        assertThatThrownBy(() -> Resources.assign(t, List.of(new Resources.Unit(session.resources().get(1), 1))))
                .isInstanceOf(EngineException.class).hasMessageContaining("already assigned");
    }
}
