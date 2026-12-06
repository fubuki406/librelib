package librelib.spec;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Change sets checked against a small file index, without ProjectLibre (docs/decisions.md D43). */
class ChangeValidatorTest {

    /**
     * <pre>
     * 1 start (milestone)
     * 2 Phase A
     * 3   a
     * 4   b        after a, assigned pm
     * 5 finish     after b
     * </pre>
     */
    private static final FileIndex FILE = new FileIndex(
            List.of(new FileIndex.TaskInfo(1, "start", "Start", 0, List.of(), List.of(), true, 1),
                    new FileIndex.TaskInfo(2, null, "Phase A", 0, List.of(), List.of(), false, 0),
                    new FileIndex.TaskInfo(3, "a", "Task A", 2, List.of(), List.of(1), false, 0),
                    new FileIndex.TaskInfo(4, "b", "Task B", 2, List.of(1), List.of(3), false, 0.25),
                    new FileIndex.TaskInfo(5, "finish", "Finish", 0, List.of(), List.of(4), true, 0)),
            List.of(new FileIndex.ResourceInfo(1, "pm", "Manager", false, "Standard"),
                    new FileIndex.ResourceInfo(2, null, "QA", false, "Standard"),
                    new FileIndex.ResourceInfo(3, "kit", "Kit", true, "Standard")),
            List.of("Standard"), "Standard");

    private static ChangeValidator.Result validate(String yaml) throws SpecException {
        return ChangeValidator.validate(SpecIO.parseChanges(yaml), FILE);
    }

    private static List<String> problems(String yaml) throws SpecException {
        return validate(yaml).problems().stream().map(SpecProblem::toString).toList();
    }

    @Test
    void validChangeSetGivesAPlan() throws Exception {
        ChangeValidator.Result r = validate("""
                project: {name: New name}
                resources:
                  - {ref: QA, remove: true}
                  - {key: dev, name: Developer, standard_rate: 600/h}
                tasks:
                  - {ref: '#3', remove_predecessors: [start]}
                  - name: Phase B
                    insert_before: finish
                    children:
                      - {ref: b, add_assign: [dev, kit 2], remove_assign: [pm], duration: 3d}
                      - {key: c, name: Task C, duration: 2d, after: [b]}
                  - {ref: finish, after: [c]}
                """);
        assertThat(r.problems()).isEmpty();
        assertThat(r.plan()).isNotNull();
        assertThat(r.plan().resourceOps()).hasSize(2);
        assertThat(r.plan().taskOps()).hasSizeGreaterThanOrEqualTo(4);
    }

    @Test
    void refsAreResolvedByKeyRowOrExactName() throws Exception {
        assertThat(problems("""
                tasks:
                  - {ref: nope, duration: 1d}
                  - {ref: '#9', duration: 1d}
                  - {ref: Task A, duration: 2d}
                  - {ref: '#2', name: Phase A1}
                """)).containsExactly(
                "error: tasks[0].ref: unknown task \"nope\" (not a key, an exact name or #row of the file, nor a key"
                        + " given to a new task earlier in the change set)",
                "error: tasks[1].ref: no task in row 9 (the file has 5 tasks; #row is the row before the change set)");
    }

    @Test
    void removedItemsCannotBeUsedLater() throws Exception {
        assertThat(problems("""
                tasks:
                  - {ref: Phase A, remove: true}
                  - {ref: b, duration: 1d}
                """)).singleElement()
                .asString().startsWith("error: tasks[1].ref: task b is removed by tasks[0]");
        // assignments are checked once the outline has no errors
        assertThat(problems("""
                resources:
                  - {ref: pm, remove: true}
                tasks:
                  - {ref: finish, add_assign: [pm]}
                """))
                .singleElement().asString()
                .startsWith("error: tasks[0].add_assign[0]: resource pm is removed by resources[0]");
    }

    @Test
    void summaryTasksTakeNoLeafFields() throws Exception {
        assertThat(problems("tasks:\n  - {ref: Phase A, duration: 2d}\n"))
                .singleElement().asString().startsWith("error: tasks[0].duration: #2 (\"Phase A\") is a summary task");
        // a leaf that becomes a summary: its own duration no longer applies
        assertThat(problems("tasks:\n  - {ref: start, duration: 1d}\n  - {name: Sub, parent: start, duration: 1d}\n"))
                .anySatisfy(s -> assertThat(s).startsWith("error: tasks[0].duration: start is a summary task"));
    }

    @Test
    void assignmentModesAreChecked() throws Exception {
        List<String> p = problems("""
                tasks:
                  - {ref: b, assign: [pm], add_assign: [QA]}
                  - {ref: a, add_assign: [pm, pm]}
                  - {ref: finish, remove_assign: [QA]}
                  - {ref: start, add_assign: [ghost]}
                """);
        assertThat(p).anySatisfy(s -> assertThat(s).startsWith("error: tasks[0].assign: assign replaces the whole list"));
        assertThat(p).anySatisfy(s -> assertThat(s).startsWith("error: tasks[1].add_assign[1]: resource pm is assigned"
                + " twice"));
        assertThat(p).anySatisfy(s -> assertThat(s).startsWith("error: tasks[2].remove_assign[0]: resource #2 (\"QA\")"
                + " is not assigned to finish"));
        assertThat(p).anySatisfy(s -> assertThat(s).startsWith("error: tasks[3].add_assign[0]: unknown resource"
                + " \"ghost\""));
        // b already has pm
        assertThat(problems("tasks:\n  - {ref: b, add_assign: [pm 50%]}\n")).singleElement().asString()
                .startsWith("error: tasks[0].add_assign[0]: resource pm is already assigned");
    }

    @Test
    void linkModesAreChecked() throws Exception {
        List<String> p = problems("""
                tasks:
                  - {ref: b, after: [start], add_predecessors: [start]}
                  - {ref: finish, add_predecessors: [b]}
                  - {ref: a, remove_predecessors: [finish]}
                  - {ref: start, after: [start]}
                  - {ref: Phase A, after: [a]}
                """);
        assertThat(p).anySatisfy(s -> assertThat(s).startsWith("error: tasks[0].after: after/predecessors replace all"));
        assertThat(p).anySatisfy(s -> assertThat(s).startsWith("error: tasks[1].add_predecessors[0]: duplicate"
                + " predecessor b"));
        assertThat(p).anySatisfy(s -> assertThat(s).startsWith("error: tasks[2].remove_predecessors[0]: finish is"
                + " not a predecessor of a"));
        assertThat(p).anySatisfy(s -> assertThat(s).contains("a task cannot depend on itself"));
        assertThat(p).anySatisfy(s -> assertThat(s).contains("a summary task and its own sub-task cannot be linked"));
    }

    @Test
    void placementIsChecked() throws Exception {
        List<String> p = problems("""
                tasks:
                  - {ref: a, parent: Phase A, insert_after: b}
                  - {ref: Phase A, parent: b}
                  - name: X
                    children:
                      - {name: Y, parent: start}
                      - {name: Z, insert_before: finish}
                """);
        assertThat(p).anySatisfy(s -> assertThat(s).startsWith("error: tasks[0]: give at most one of parent,"
                + " insert_before, insert_after"));
        assertThat(p).anySatisfy(s -> assertThat(s).startsWith("error: tasks[1].parent: a task cannot be placed under"));
        assertThat(p).anySatisfy(s -> assertThat(s).startsWith("error: tasks[2].children[0].parent: a task under"
                + " children belongs to the enclosing task"));
        assertThat(p).anySatisfy(s -> assertThat(s).startsWith("error: tasks[2].children[1].insert_before: finish is"
                + " not a sub-task of"));
    }

    @Test
    void newItemsNeedNamesAndUniqueKeys() throws Exception {
        List<String> p = problems("""
                resources:
                  - {key: pm, name: Second manager}
                  - {standard_rate: 1/h}
                tasks:
                  - {key: a, name: Again}
                  - {duration: 1d}
                  - {remove: true}
                """);
        assertThat(p).anySatisfy(s -> assertThat(s).startsWith("error: resources[0].key: key \"pm\" is already used"));
        assertThat(p).anySatisfy(s -> assertThat(s).startsWith("error: resources[1].name: required for a new resource"));
        assertThat(p).anySatisfy(s -> assertThat(s).startsWith("error: tasks[0].key: key \"a\" is already used"));
        assertThat(p).anySatisfy(s -> assertThat(s).startsWith("error: tasks[1].name: required for a new task"));
        assertThat(p).anySatisfy(s -> assertThat(s).startsWith("error: tasks[2].remove: remove needs ref"));
    }

    @Test
    void oneEntryPerItem() throws Exception {
        assertThat(problems("tasks:\n  - {ref: a, duration: 1d}\n  - {ref: Task A, name: A2}\n"))
                .singleElement().asString().startsWith("error: tasks[1].ref: already changed by tasks[0]");
    }

    @Test
    void calendarsAreChecked() throws Exception {
        List<String> p = problems("""
                calendar:
                  name: Missing
                  exceptions:
                    - {date: 2026-10-14, reset: true, working: false}
                calendars:
                  - {name: Night Shift}
                  - {name: Standard, copy_of: 24 Hours}
                  - {name: Шестиденка, copy_of: Nope}
                """);
        assertThat(p).anySatisfy(s -> assertThat(s).startsWith("error: calendar.name: unknown calendar \"Missing\""));
        assertThat(p).anySatisfy(s -> assertThat(s).startsWith("error: calendars[0].name: \"Night Shift\" is a built-in"
                + " calendar name"));
        assertThat(p).anySatisfy(s -> assertThat(s).startsWith("error: calendars[1].name: \"Standard\" is a built-in"
                + " calendar name"));
        assertThat(p).anySatisfy(s -> assertThat(s).startsWith("error: calendars[2].copy_of: unknown calendar"
                + " \"Nope\""));
        assertThat(p).anySatisfy(s -> assertThat(s).contains("calendar.exceptions[0]"));
    }

    @Test
    void resetIsAnErrorInBuildSpecs() throws Exception {
        ProjectSpec s = SpecIO.parse("""
                project: {name: P}
                calendar:
                  exceptions:
                    - {date: 2026-10-14, reset: true}
                """);
        assertThat(SpecValidator.validate(s)).extracting(SpecProblem::toString)
                .anySatisfy(m -> assertThat(m).startsWith("error: calendar.exceptions[0].reset:"));
    }

    @Test
    void progressFieldsAreChecked() throws Exception {
        assertThat(problems("""
                tasks:
                  - {ref: a, percent_complete: 120}
                  - {ref: start, percent_complete: 50}
                  - {ref: Phase A, actual_start: 2026-10-06, pause: 1d}
                  - {ref: b, pause: 1d, resume: 2026-10-12}
                  - {ref: finish, actual_finish: 2026-10-07, percent_complete: 40}
                """)).containsExactly(
                "error: tasks[0].percent_complete: % complete \"120\" must be at most 100",
                "error: tasks[1].percent_complete: #1 (\"Start\") is a milestone (no duration): it is 0% or 100% complete",
                "error: tasks[2].actual_start: #2 (\"Phase A\") is a summary task (it has sub-tasks) and takes its dates, work and cost from them;"
                        + " remove actual_start",
                "error: tasks[2].pause: #2 (\"Phase A\") is a summary task (it has sub-tasks) and takes its dates, work and cost from them;"
                        + " remove pause",
                "error: tasks[3].pause: give pause (how long) or resume (when the work goes on), not both",
                "error: tasks[4].percent_complete: #5 (\"Finish\") is a milestone (no duration): it is 0% or 100% complete",
                "error: tasks[4].actual_finish: an actual finish makes the task 100% complete; drop percent_complete"
                        + " or set it to 100");
    }

    @Test
    void aPauseNeedsATaskInProgress() throws Exception {
        assertThat(problems("tasks: [{ref: b, pause: 1d}]")).isEmpty(); // Task B is 25 % complete in the file
        assertThat(problems("tasks: [{ref: a, pause: 1d}]")).singleElement().asString()
                .startsWith("error: tasks[0].pause: a pause splits the remaining work of a task in progress");
        assertThat(problems("tasks: [{ref: a, percent_complete: 30, resume: 2026-10-20}]")).isEmpty();
        assertThat(problems("tasks: [{ref: b, percent_complete: 100, pause: 0d}]")).hasSize(2);
    }

    @Test
    void constraintsAreChecked() throws Exception {
        assertThat(problems("""
                tasks:
                  - {ref: a, constraint: {type: must_start}}
                  - {ref: b, constraint: {type: must_start_on}}
                  - {ref: start, constraint: {type: asap, date: 2026-10-06}}
                  - {ref: Phase A, constraint: {type: snet, date: 2026-10-06}}
                  - {ref: finish, constraint: {type: fnlt, date: 2026-10-35}, deadline: soon}
                """)).containsExactly(
                "error: tasks[0].constraint.type: bad constraint type \"must_start\": use one of asap, alap,"
                        + " must_start_on, must_finish_on, start_no_earlier_than, start_no_later_than,"
                        + " finish_no_earlier_than, finish_no_later_than (or asap, alap, mso, mfo, snet, snlt, fnet, fnlt)",
                "error: tasks[1].constraint.date: required for must_start_on",
                "error: tasks[2].constraint.date: asap takes no date; remove it",
                "error: tasks[3].constraint: #2 (\"Phase A\") is a summary task (it has sub-tasks) and takes its dates, work and cost from them;"
                        + " remove constraint",
                "error: tasks[4].constraint.date: bad date/time \"2026-10-35\": expected YYYY-MM-DDTHH:MM or YYYY-MM-DD",
                "error: tasks[4].deadline: bad date/time \"soon\": expected YYYY-MM-DDTHH:MM or YYYY-MM-DD");
    }

    @Test
    void baselineAndUpdateProjectAreChecked() throws Exception {
        ChangeValidator.Result ok = validate("""
                baseline: {action: save, tasks: [Phase A, start]}
                update_project: {complete_through: 2026-10-12}
                """);
        assertThat(ok.problems()).isEmpty();
        assertThat(ok.plan().baseline().tasks()).hasSize(2);
        assertThat(ok.plan().updateProject().prorated()).isTrue();
        assertThat(problems("""
                baseline: keep
                update_project: {complete_through: 2026-10-12, reschedule_after: 2026-10-12}
                """)).containsExactly(
                "error: baseline: expected save or clear (got \"keep\")",
                "error: update_project: give one of complete_through (mark the work done through that day) and"
                        + " reschedule_after (move the unfinished work after that day)");
        assertThat(problems("""
                baseline: {action: clear, tasks: [nope, a, a]}
                update_project: {reschedule_after: 2026-10-12, progress: prorated, tasks: []}
                """)).containsExactly(
                "error: baseline.tasks[0]: unknown task \"nope\" (not a key, an exact name or #row of the file, nor"
                        + " a key given to a new task earlier in the change set)",
                "error: baseline.tasks[2]: #3 (\"Task A\") is listed twice",
                "error: update_project.progress: goes with complete_through only",
                "error: update_project.tasks: empty: leave tasks out for the whole project");
    }
}
