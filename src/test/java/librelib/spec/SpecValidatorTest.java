package librelib.spec;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SpecValidatorTest {

    private static List<String> problems(String yaml) throws SpecException {
        return SpecValidator.validate(SpecIO.parse(yaml)).stream().map(SpecProblem::toString).toList();
    }

    private static final String HEAD = "project: {name: P, start: 2026-10-06}\n";

    @Test
    void minimalSpecIsValid() throws Exception {
        assertThat(problems(HEAD)).isEmpty();
        assertThat(problems(HEAD + "tasks: [{name: A}]")).isEmpty();
    }

    @Test
    void projectIsRequired() throws Exception {
        assertThat(problems("tasks: []")).containsExactly("error: project: required: give at least name and start");
        assertThat(problems("project: {manager: X}")).containsExactly(
                "error: project.name: required", "error: project.start: required, e.g. 2026-10-06T08:00");
    }

    @Test
    void calendarProblems() throws Exception {
        assertThat(problems(HEAD + """
                calendar:
                  name: Нічна
                  days_per_month: 0
                  week: {mon-fri: [], sat: off, sun: [], fri: ["08:00-12:00"]}
                  exceptions:
                    - {date: 2026-10-14}
                    - {date: 2026-10-20, to: 2026-10-19, working: false}
                    - {date: 2026-10-14, working: false}
                    - {date: 2026-10-21, working: false, hours: ["08:00-12:00"]}
                    - {date: 2026-10-01, to: 2027-12-01, working: false}
                """)).containsExactly(
                "error: calendar.name: unknown calendar \"Нічна\" (built-in: Standard, 24 Hours, Night Shift,"
                        + " or define it under calendars)",
                "error: calendar.days_per_month: must be greater than 0 and at most 31",
                "error: calendar.week.fri: fri is given more than once",
                "error: calendar.week: a calendar needs at least one working week day",
                "error: calendar.exceptions[0]: give hours (e.g. [\"08:00-12:00\", \"13:00-16:00\"]) or working: false",
                "error: calendar.exceptions[1].to: is before date",
                "error: calendar.exceptions[2]: 2026-10-14 is already set by calendar.exceptions[0]",
                "error: calendar.exceptions[3]: working: false contradicts the hours given",
                "error: calendar.exceptions[4].to: ranges are limited to 366 days");
        assertThat(problems(HEAD + "calendar: {week: {mon-sun: off}}"))
                .containsExactly("error: calendar.week: a calendar needs at least one working week day");
    }

    @Test
    void namedCalendars() throws Exception {
        assertThat(problems(HEAD + """
                calendars:
                  - {name: A, copy_of: B}
                  - {name: B, copy_of: 24 Hours}
                  - {name: B}
                  - {name: Night Shift}
                calendar: {name: B}
                """)).containsExactly(
                "error: calendars[0].copy_of: unknown calendar \"B\" (use a built-in one: Standard, 24 Hours,"
                        + " Night Shift, or one listed earlier)",
                "warning: calendars[0]: calendar \"A\" is not used by the project or a resource;"
                        + " ProjectLibre saves only calendars that the project, a task or a resource uses",
                "error: calendars[2].name: duplicate calendar name \"B\"",
                "error: calendars[3].name: \"Night Shift\" is a built-in calendar; choose another name (to change the"
                        + " project's copy of it, use calendar.week / calendar.exceptions)");
    }

    @Test
    void taskProblems() throws Exception {
        assertThat(problems(HEAD + """
                tasks:
                  - {key: a, name: A, duration: 2 days}
                  - {key: a, name: " "}
                  - {key: "x y", name: X}
                  - name: P
                    duration: 1d
                    milestone: true
                    children: [{name: C}]
                """)).containsExactly(
                "error: tasks[0].duration: bad duration \"2 days\": expected a number and a unit (min, h, d, w, mo),"
                        + " e.g. 2d, 4.75d, 16h, 1w, 0d (milestone); add ? for an estimate (5d?)",
                "error: tasks[1].name: required",
                "error: tasks[1].key: duplicate key \"a\" (also at tasks[0])",
                "error: tasks[2].key: keys are one word of letters, digits, _ . - (got \"x y\")",
                "error: tasks[3].duration: a summary task (with children) takes its dates, work and cost from its children;"
                        + " remove duration",
                "error: tasks[3].milestone: a summary task (with children) takes its dates, work and cost from its children;"
                        + " remove milestone");
    }

    @Test
    void linkProblems() throws Exception {
        assertThat(problems(HEAD + """
                tasks:
                  - {key: a, name: Same, after: [a]}
                  - {key: b, name: Same}
                  - {key: c, name: C, after: [b, "#2"], predecessors: [Same, "#9", "b XX"]}
                  - key: p
                    name: P
                    children:
                      - {key: d, name: D, after: [p]}
                  - {key: e, name: E, predecessors: ["b SS+2d", "C FS-1d", "#1FF"]}
                """)).containsExactly(
                "error: tasks[0].after[0]: a task cannot depend on itself",
                "error: tasks[2].after[1]: duplicate predecessor b",
                "error: tasks[2].predecessors[0]: \"Same\" matches 2 tasks; give them keys",
                "error: tasks[2].predecessors[1]: no task in row 9 (the spec has 6 tasks)",
                "error: tasks[2].predecessors[2]: unknown task \"b XX\" (not a key, an exact name or #row)",
                "error: tasks[3].children[0].after[0]: a summary task and its own sub-task cannot be linked (p)");
    }

    @Test
    void requireThrowsOnErrorsAndReturnsWarnings() throws Exception {
        assertThatThrownBy(() -> SpecValidator.require(SpecIO.parse("project: {name: P}")))
                .isInstanceOf(SpecException.class).hasMessageContaining("project.start");
        assertThat(SpecValidator.require(SpecIO.parse(HEAD + "calendars: [{name: X}]")))
                .singleElement().matches(p -> !p.error());
    }

    // ---------------------------------------------------------------- M4: resources and assignments

    @Test
    void validResourcesAndAssignments() throws Exception {
        assertThat(problems(HEAD + """
                calendars: [{name: Вечірня, week: {mon-fri: ["14:00-22:00"]}}]
                resources:
                  - {key: pm, name: Менеджер, initials: M, group: Mgmt, max_units: 50%, standard_rate: 550/h,
                     overtime_rate: 825, cost_per_use: 0, accrue_at: start, calendar: Вечірня, email: a@b.c, notes: n}
                  - {key: kit, name: Комплект, type: material, material_label: шт., standard_rate: 120,
                     cost_per_use: 240000, accrue_at: End}
                  - {name: Сервер 2}
                tasks:
                  - {key: a, name: A, duration: 2d, assign: [pm, "kit 2"], type: fixed_duration,
                     effort_driven: false, fixed_cost: 100, fixed_cost_accrual: prorated}
                  - {name: B, assign: ["Менеджер 50%", Сервер 2, "#2 1.5"], type: fixed-work}
                """)).isEmpty();
    }

    @Test
    void resourceProblems() throws Exception {
        assertThat(problems(HEAD + """
                resources:
                  - {key: a, name: A, type: human, max_units: "1.5", standard_rate: 550/hour}
                  - {key: a, name: " ", overtime_rate: -1, cost_per_use: -5, accrue_at: later, calendar: Нічна}
                  - {name: K, type: material, max_units: 100%, overtime_rate: 1/h, calendar: Standard,
                     standard_rate: 10/h}
                  - {name: W, material_label: шт.}
                  - {name: K}
                """)).containsExactly(
                "error: resources[0].type: bad resource type \"human\": use one of work, material",
                "error: resources[0].max_units: bad units \"1.5\": expected a percentage, e.g. 100%, 50%, 200%",
                "error: resources[0].standard_rate: bad rate \"550/hour\": expected an amount per time unit, e.g."
                        + " 550/h, 4400/d (min, h, d, w, mo; no unit = per hour)",
                "error: resources[1].name: required",
                "error: resources[1].key: duplicate key \"a\" (also at resources[0])",
                "error: resources[1].overtime_rate: bad rate \"-1\": expected an amount per time unit, e.g. 550/h,"
                        + " 4400/d (min, h, d, w, mo; no unit = per hour)",
                "error: resources[1].cost_per_use: must not be negative",
                "error: resources[1].accrue_at: bad accrual \"later\": use one of start, end, prorated",
                "error: resources[1].calendar: unknown calendar \"Нічна\" (built-in: Standard, 24 Hours, Night Shift,"
                        + " or define it under calendars)",
                "error: resources[2].max_units: material resources have no max units (it applies to work resources)",
                "error: resources[2].overtime_rate: material resources have no overtime rate (it applies to work"
                        + " resources)",
                "error: resources[2].standard_rate: bad rate \"10/h\": a material resource's rate is a price per unit"
                        + " (e.g. 120), without a time unit",
                "error: resources[3].material_label: only material resources have a material label",
                "warning: resources[4].name: the name \"K\" is also used by resources[2]; assign them by key (the"
                        + " GUI's Resource Names column cannot tell them apart)");
    }

    @Test
    void assignmentProblems() throws Exception {
        assertThat(problems(HEAD + """
                resources:
                  - {key: pm, name: PM}
                  - {key: kit, name: Kit, type: material}
                tasks:
                  - {name: A, assign: [pm, pm, nobody, "pm 0%", "kit 50%", ""]}
                  - {name: B, assign: ["pm 50", "kit 0", "#9"]}
                  - {name: C, type: fixed_work, effort_driven: false, fixed_cost: -1, fixed_cost_accrual: x}
                  - {name: D, type: fixed, children: [{name: E}], assign: pm, effort_driven: true}
                """)).containsExactly(
                "error: tasks[0].assign[1]: resource pm is assigned twice",
                "error: tasks[0].assign[2]: unknown resource \"nobody\" (not a key, an exact name or #row under"
                        + " resources)",
                "error: tasks[0].assign[3]: resource pm is assigned twice",
                "error: tasks[0].assign[4]: a material resource is assigned by quantity, e.g. \"kit 2\", not a"
                        + " percentage",
                "error: tasks[0].assign[5]: empty assignment",
                "error: tasks[1].assign[0]: a work resource is assigned in percent, e.g. \"pm 50%\" (100% = full"
                        + " time)",
                "error: tasks[1].assign[1]: quantity must be greater than 0 and at most 1000000",
                "error: tasks[1].assign[2]: no resource in row 9 (the spec has 2 resources)",
                "error: tasks[2].effort_driven: a fixed_work task is always effort driven in ProjectLibre;"
                        + " remove effort_driven: false or choose another type",
                "error: tasks[2].fixed_cost: must not be negative",
                "error: tasks[2].fixed_cost_accrual: bad accrual \"x\": use one of start, end, prorated",
                "error: tasks[3].assign: a summary task (with children) takes its dates, work and cost from its"
                        + " children; remove assign",
                "error: tasks[3].type: a summary task (with children) takes its dates, work and cost from its"
                        + " children; remove type",
                "error: tasks[3].effort_driven: a summary task (with children) takes its dates, work and cost from"
                        + " its children; remove effort_driven");
        // units 0% is reported once the duplicate check passes
        assertThat(problems(HEAD + "resources: [{key: pm, name: PM}]\ntasks: [{name: A, assign: \"pm 0%\"}]"))
                .containsExactly("error: tasks[0].assign[0]: units \"0%\" must be greater than 0% and at most"
                        + " 100000%");
    }

    @Test
    void editedBuiltInProjectCalendarWithResourcesIsAWarning() throws Exception {
        String edits = "calendar: {exceptions: [{date: 2026-10-14, working: false}]}\n";
        assertThat(problems(HEAD + edits + "resources: [{name: R}]")).singleElement().asString()
                .startsWith("warning: calendar: the project calendar is the built-in \"Standard\" with week or"
                        + " exception edits, and resources use it");
        // no resources, or every resource on its own named calendar: nothing to lose
        assertThat(problems(HEAD + edits)).isEmpty();
        assertThat(problems(HEAD + edits + "calendars: [{name: X}]\nresources: [{name: R, calendar: X}]"))
                .isEmpty();
        // a named project calendar keeps its edits for the resources
        assertThat(problems(HEAD + "calendars: [{name: X, exceptions: [{date: 2026-10-14, working: false}]}]\n"
                + "calendar: {name: X}\nresources: [{name: R}]")).isEmpty();
    }
}
