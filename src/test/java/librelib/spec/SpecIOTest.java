package librelib.spec;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SpecIOTest {

    @Test
    void readsYamlWithSnakeCaseAndSingleValuesAsLists() throws Exception {
        ProjectSpec s = SpecIO.parse("""
                project: {name: P, start: 2026-10-06T08:00, manager: Кнопов Георгій}
                calendar:
                  hours_per_day: 7.5
                  week: {sat: 08:00-12:00, sun: off}
                  exceptions:
                    - {date: 2026-10-14, working: false}
                calendars:
                  - {name: Нічна, copy_of: Night Shift}
                tasks:
                  - {key: a, name: A, duration: 2d}
                  - key: b
                    name: B
                    after: a
                    children:
                      - {name: C, duration: 5, predecessors: "a SS+1d"}
                """);
        assertThat(s.project().manager()).isEqualTo("Кнопов Георгій");
        assertThat(s.project().start()).isEqualTo("2026-10-06T08:00");
        assertThat(s.calendar().hoursPerDay()).isEqualTo(7.5);
        assertThat(s.calendar().week()).containsEntry("sat", java.util.List.of("08:00-12:00"))
                .containsEntry("sun", java.util.List.of("off"));
        assertThat(s.calendar().exceptions().get(0).working()).isFalse();
        assertThat(s.calendars().get(0).copyOf()).isEqualTo("Night Shift");
        assertThat(s.tasks().get(1).after()).containsExactly("a");
        assertThat(s.tasks().get(1).children().get(0).duration()).isEqualTo("5");
        assertThat(s.tasks().get(1).children().get(0).predecessors()).containsExactly("a SS+1d");
        assertThat(s.tasks().get(0).children()).isEmpty();
    }

    @Test
    void unknownFieldsAreErrorsWithPath() {
        assertThatThrownBy(() -> SpecIO.parse("project: {name: P, start: 2026-10-06}\ntasks:\n  - {name: A, durtion: 2d}\n"))
                .isInstanceOf(SpecException.class)
                .hasMessageContaining("tasks[0]: unknown field 'durtion'")
                .hasMessageContaining("allowed: after, assign, children, constraint, deadline, duration");
        assertThatThrownBy(() -> SpecIO.parse("project: {name: P}\nsteps:\n  - {baseline: save, base: x}\n"))
                .hasMessageContaining("steps[0]: unknown field 'base'");
    }

    @Test
    void typeErrorsAndDuplicatesAreReported() {
        assertThatThrownBy(() -> SpecIO.parse("project: {name: P}\ncalendar: {hours_per_day: eight}\n"))
                .hasMessageContaining("calendar.hours_per_day");
        assertThatThrownBy(() -> SpecIO.parse("project: {name: P}\ntasks:\n  - {name: A, duration: [1]}\n"))
                .hasMessageContaining("tasks[0].duration: expected text, got a list");
        assertThatThrownBy(() -> SpecIO.parse("project: {name: P}\nproject: {name: Q}\n"))
                .hasMessageContaining("project");
        assertThatThrownBy(() -> SpecIO.parse("  \n")).hasMessageContaining("empty");
    }

    @Test
    void examplesParseAndValidate() throws Exception {
        List<Path> examples;
        try (Stream<Path> files = Files.list(Path.of("examples"))) {
            examples = files.filter(p -> p.toString().endsWith(".yaml")).sorted().toList();
        }
        assertThat(examples).extracting(p -> p.getFileName().toString())
                .contains("lab1.yaml", "lab1_saturday_calendar.yaml", "lab2.yaml", "lab3.yaml");
        for (Path f : examples) {
            if (f.getFileName().toString().endsWith("_changes.yaml")) {
                // change sets are validated against the file they change (ApplyEngineTest)
                ChangeSet c = SpecIO.readChanges(f);
                assertThat(c.hasOwnChanges() || !c.steps().isEmpty()).as(f.toString()).isTrue();
                continue;
            }
            ProjectSpec s = SpecIO.read(f);
            assertThat(SpecValidator.validate(s)).as(f.toString()).noneMatch(SpecProblem::error);
        }
    }

    @Test
    void changeSetsParseWithNullMeaningKeep() throws Exception {
        ChangeSet c = SpecIO.parseChanges("""
                project: {name: BSMS 2}
                calendar:
                  exceptions:
                    - {date: 2026-10-14, reset: true}
                resources:
                  - {ref: qa, remove: true}
                  - {key: ux, name: UX, standard_rate: 500/h}
                tasks:
                  - {ref: a, duration: 3d, add_assign: [ux], remove_predecessors: [b]}
                  - {ref: b, after: []}
                  - name: Phase
                    insert_after: a
                    children:
                      - {ref: c}
                      - {key: d, name: D, duration: 1d}
                """);
        assertThat(c.project().name()).isEqualTo("BSMS 2");
        assertThat(c.calendar().exceptions().get(0).reset()).isTrue();
        assertThat(c.resources().get(0).isRemove()).isTrue();
        assertThat(c.resources().get(1).standardRate()).isEqualTo("500/h");
        TaskChange a = c.tasks().get(0);
        assertThat(a.after()).isNull();
        assertThat(a.assign()).isNull();
        assertThat(a.replacesLinks()).isFalse();
        assertThat(a.addAssign()).containsExactly("ux");
        assertThat(a.removePredecessors()).containsExactly("b");
        assertThat(c.tasks().get(1).after()).isEmpty();
        assertThat(c.tasks().get(1).replacesLinks()).isTrue();
        assertThat(c.tasks().get(2).insertAfter()).isEqualTo("a");
        assertThat(c.tasks().get(2).children()).extracting(TaskChange::ref).containsExactly("c", null);
    }

    @Test
    void changeSetUnknownFieldsAreErrorsWithPath() {
        assertThatThrownBy(() -> SpecIO.parseChanges("tasks:\n  - {ref: a, durtion: 2d}\n"))
                .isInstanceOf(SpecException.class)
                .hasMessageContaining("tasks[0]: unknown field 'durtion'");
        assertThatThrownBy(() -> SpecIO.parseChanges("tasks:\n  - {ref: a, remove: maybe}\n"))
                .isInstanceOf(SpecException.class)
                .hasMessageContaining("tasks[0].remove");
    }

    @Test
    void trackingSectionsParse() throws Exception {
        ChangeSet c = SpecIO.parseChanges("""
                baseline: save
                update_project: {complete_through: 2026-10-12, tasks: [req]}
                tasks:
                  - {ref: a, percent_complete: 50%, pause: 1d, constraint: {type: mso, date: 2026-10-23}, deadline: 2026-10-30}
                steps:
                  - baseline: {action: clear, tasks: [a, b]}
                  - {tasks: [{ref: a, actual_start: 2026-10-06, actual_finish: 2026-10-07T12:00, resume: 2026-10-09}]}
                """);
        assertThat(c.baseline()).isEqualTo(new BaselineSpec("save", null));
        assertThat(c.updateProject().completeThrough()).isEqualTo("2026-10-12");
        assertThat(c.tasks().get(0).constraint()).isEqualTo(new ConstraintSpec("mso", "2026-10-23"));
        assertThat(c.tasks().get(0).percentComplete()).isEqualTo("50%");
        assertThat(c.steps()).hasSize(2);
        assertThat(c.steps().get(0).baseline().tasks()).containsExactly("a", "b");
        assertThat(c.steps().get(1).tasks().get(0).resume()).isEqualTo("2026-10-09");
        ProjectSpec p = SpecIO.parse("""
                project: {name: P, start: 2026-10-05}
                tasks:
                  - {key: a, name: A, duration: 1d, constraint: {type: alap}, deadline: 2026-10-09}
                steps: [{baseline: save}]
                """);
        assertThat(p.tasks().get(0).constraint().type()).isEqualTo("alap");
        assertThat(p.steps()).hasSize(1);
    }
}
