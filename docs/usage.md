# librelib usage guide

How to make, change, inspect and draw ProjectLibre `.pod` files with librelib, from the first lab to the last. Written
for an AI agent working from the docs alone, and for its human. Everything here can be run; the files under
`examples/` are built by the test suite, so they always work.

Contents: [1 Setup](#1-setup) · [2 The loop](#2-the-loop) · [3 Lab by lab](#3-lab-by-lab) ·
[4 Spec reference](#4-spec-reference) · [5 Change sets](#5-change-sets-apply) · [6 Reading results](#6-reading-results-show-and-check) ·
[7 Diagrams](#7-diagrams-render) · [8 Errors and how to fix them](#8-errors-and-how-to-fix-them) ·
[9 ProjectLibre behaviours to know](#9-projectlibre-behaviours-to-know)

## 1. Setup

Needs **Java 21** (Temurin JDK) and **ProjectLibre 1.9.x** installed (Windows installer or the official Linux `.deb`).
librelib drives ProjectLibre's own classes, so files come out as the GUI would write them.

```sh
./gradlew installDist                       # Windows: gradlew.bat installDist
build/install/librelib/bin/librelib doctor  # Windows: build\install\librelib\bin\librelib.bat doctor
```

- `doctor` must end with `Result: OK`. It checks Java, the ProjectLibre jar and version, fonts with Cyrillic glyphs and a
  build → save → re-open smoke test.
- The launcher needs `JAVA_HOME` (or `java` on `PATH`). In Git Bash on Windows:
  `export JAVA_HOME="/c/Program Files/Eclipse Adoptium/jdk-21.0.13.10002-hotspot"` (adjust to the installed version).
- ProjectLibre is found automatically (`C:\Program Files\ProjectLibre\…`, `/opt/projectlibre/…`). Otherwise set
  `LIBRELIB_PROJECTLIBRE_HOME` or pass `--projectlibre PATH` (jar or install folder).
- Below, `librelib` means that launcher. On Windows, write output with `-o FILE` rather than `>`: `-o` always writes
  UTF-8.

## 2. The loop

```
 write/edit YAML ──▶ build --dry-run ──▶ build -o X.pod ──▶ check ──▶ show ──▶ render
                         ▲   (errors with paths)                │
                         └──────────── fix the spec ◀───────────┘
 next lab:  write a change set ──▶ apply X.pod CHANGES.yaml --dry-run ──▶ apply … -o Y.pod ──▶ check / show / render
 a file made in the GUI:  dump X.pod --add-keys -o X.yaml  (then a change set against its keys, or edit and rebuild)
```

| Command | What it does |
|---|---|
| `librelib build SPEC.yaml -o OUT.pod [--dry-run]` | a new file from a spec (§4) |
| `librelib apply FILE.pod CHANGES.yaml [-o OUT.pod] [--dry-run]` | change a file (§5); without `-o` in place, the old file kept as `FILE.pod.bak` |
| `librelib show FILE.pod [sections] [-f table\|md\|json\|csv] [-o FILE]` | what ProjectLibre computed (§6) |
| `librelib check FILE.pod [--strict]` | the lab rules (§6.2) |
| `librelib render FILE.pod --view VIEW -o OUT.png\|.svg` | report diagrams (§7) |
| `librelib dump FILE.pod [--add-keys] [-o SPEC.yaml]` | a spec of any file's inputs (§5.3) |
| `librelib schema [--changes] [-o FILE]` | JSON Schema of specs / change sets, every field described (does not need ProjectLibre) |
| `librelib doctor` | environment check |

**Exit codes:** 0 ok · 1 the spec or change set has problems, or `check` found errors (warnings too with `--strict`) ·
2 engine, file or usage error (e.g. a view the file cannot have). Problems go to stderr as `error: <path>: <message>`;
nothing is written when there is an error.

Tips for agents:
- Always `--dry-run` first; it validates everything and builds in memory.
- Use `show -f json` to read results programmatically (snake_case, absent values left out); `-f md` for report tables.
- Give every task and resource a `key`: keys are stored in the file (Text30), so later change sets can refer to them.
- `librelib schema -o spec.schema.json` gives editors and agents completion and a quick structural check; librelib's own
  validation is stricter (refs, calendars, summary rules) and says exactly where the problem is.

## 3. Lab by lab

The labs are incremental: each starts from the previous lab's file. Lab 5 starts from the plan after Lab 4's fix 1,
which is exactly the Lab 3 file, so the example applies it to `out/lab3.pod` (applying it to `out/lab4-fix1.pod` gives the
same; on `lab4-fix2.pod` it works too, with the later finish). The commands use the examples; replace them with your
own spec and change sets. Make an output folder first (`mkdir out`). **For the report** marks what usually goes into
that lab's report; the other commands are for checking.

### Lab 1: project, calendar, tasks, milestones

Spec: `examples/lab1.yaml` (project information, 8 h/day · 40 h/week · 20 days/month, a short day and a holiday, a flat
task list with estimates, 4 milestones). Optional part: `examples/lab1_saturday_calendar.yaml` (a new calendar with
working Saturday mornings, assigned to the project).

```sh
librelib build examples/lab1.yaml -o out/lab1.pod
librelib show out/lab1.pod                       # project, statistics, tasks, calendars
librelib show out/lab1.pod --tasks -f md -o out/lab1-tasks.md
librelib render out/lab1.pod -o out/lab1-gantt.png --width 950 --dpi 192
```

Lab 1 has no links yet, so every task starts at the project start (`check` will say so; that is expected until Lab 2).
"Adjust task dates" in Lab 1 is a constraint: `constraint: {type: start_no_earlier_than, date: 2026-10-08}` (§4.5).

**For the report:** the task table (`show --tasks -f md`) and the Gantt chart.

### Lab 2: links and phases

Spec `examples/lab2.yaml`, or the change set `examples/lab2_changes.yaml` applied to the Lab 1 file (phases, moves,
links: FS, `SS+2d`, `FF`, `FS-1d`).

```sh
librelib apply out/lab1.pod examples/lab2_changes.yaml -o out/lab2.pod
librelib check out/lab2.pod                      # ≥ 4 milestones, all linked, one at the finish
librelib show out/lab2.pod --tasks               # with predecessors and successors
librelib render out/lab2.pod -o out/lab2-gantt.png --width 950
librelib render out/lab2.pod --view network -o out/lab2-pert.png --width 950 --box-width 300
```

**For the report:** the task table with links (`show out/lab2.pod --tasks -f md -o out/lab2-tasks.md`), the Gantt
chart and the network diagram; `check` shows the milestone rules hold.

### Lab 3: resources and assignments

Spec `examples/lab3.yaml`, or `examples/lab3_changes.yaml` on the Lab 2 file (a named project calendar, 10 work and 3
material resources, assignments).

```sh
librelib apply out/lab2.pod examples/lab3_changes.yaml -o out/lab3.pod
librelib show out/lab3.pod --resources --assignments
librelib show out/lab3.pod --tasks -f md -o out/lab3-tasks.md    # with resources, work, cost
librelib render out/lab3.pod --view resource-sheet -o out/lab3-resources.png
librelib render out/lab3.pod -o out/lab3-gantt.png --scale weeks  # resource names after the bars
librelib render out/lab3.pod --view rbs -o out/lab3-rbs.png --width 950
```

**For the report:** the resource sheet image (or `show --resources -f md`), the assignments table, the Gantt chart with
resource names, the RBS.

### Lab 4: analysis, over-allocation and two fixes

`examples/lab4_changes.yaml` creates the conflict (one engineer on two overlapping tasks); `lab4_fix_engineer_changes.yaml`
(another resource) and `lab4_fix_delay_changes.yaml` (reschedule) are the two fixes the lab asks for.

```sh
librelib apply out/lab3.pod examples/lab4_changes.yaml -o out/lab4.pod
librelib show out/lab4.pod --critical            # early/late dates, free and total slack, critical rows
librelib show out/lab4.pod --usage --by week     # Resource Usage, "!" where over, over-allocation periods
librelib show out/lab4.pod --task-usage --by week -f md -o out/lab4-task-usage.md
librelib check out/lab4.pod                      # warning: who, when, peak, which tasks
librelib render out/lab4.pod --view resource-chart --resource ioteng -o out/lab4-histogram.png
librelib render out/lab4.pod --view resource-usage --by week -o out/lab4-resource-usage.png
librelib render out/lab4.pod --view task-usage --by week -o out/lab4-task-usage.png
librelib render out/lab4.pod --columns name,duration,free_slack,total_slack,start,finish -o out/lab4-slack.png

librelib apply out/lab4.pod examples/lab4_fix_engineer_changes.yaml -o out/lab4-fix1.pod
librelib apply out/lab4.pod examples/lab4_fix_delay_changes.yaml -o out/lab4-fix2.pod
librelib check out/lab4-fix2.pod                 # no over-allocation; show --critical: the later finish
```

**For the report:** the critical-path table (`show --critical -f md`), the usage tables or images, the histogram of the
over-allocated resource with the `check` warning, then for each fix its `check` result, histogram
(`render out/lab4-fix1.pod --view resource-chart --resource ioteng`) and, for fix 2, the later finish (`show --critical`).

### Lab 5: baseline, progress, pause, constraints

`examples/lab5_changes.yaml` on the Lab 3 file: `steps` save the baseline first (see above for why the Lab 3 file), then enter progress (Update Project,
% complete) and a Must Start On constraint. `lab5_pause_changes.yaml` makes a real pause (a split).

```sh
librelib apply out/lab3.pod examples/lab5_changes.yaml -o out/lab5.pod
librelib show out/lab5.pod --costs               # % complete, cost, actual, remaining, baseline, variance, work
librelib show out/lab5.pod --costs -f md -o out/lab5-costs.md
librelib show out/lab5.pod --tracking            # actual dates, baseline vs current, variances, constraints
librelib render out/lab5.pod --view tracking-gantt -o out/lab5-tracking.png --width 950
librelib check out/lab5.pod
```

**For the report:** the cost table (`--costs -f md`), the tracking table (`--tracking -f md`) and the tracking Gantt.

### Lab 6: statistics

```sh
librelib show out/lab5.pod --stats               # Project > Statistics: start, finish, duration, work, cost:
librelib show out/lab5.pod --stats -f md -o out/stats.md   # current, baseline, actual, remaining
```

## 4. Spec reference

A spec is one YAML (or JSON) file for `build`. Field names are snake_case. Unknown fields and duplicate keys are errors;
where a list is expected a single value works too (`after: start`). `librelib schema` prints all of this as JSON Schema.

```yaml
project:
  name: BSMS                          # required
  manager: Кнопов Георгій
  start: 2026-10-06T08:00             # required; a date alone = 08:00. Scheduling is forward from the start
  notes: Пілотний проєкт
calendar:
  name: Standard                      # Standard (default) | 24 Hours | Night Shift | a name from calendars
  hours_per_day: 8                    # what 1d, 1w, 1mo mean (defaults 8 / 40 / 20; saved in the file)
  hours_per_week: 40
  days_per_month: 20
  week: {sat: ["08:00-12:00"], sun: off}
  exceptions:
    - {date: 2026-10-13, hours: ["08:00-12:00", "13:00-16:00"]}   # short day
    - {date: 2026-10-14, working: false}                          # holiday
    - {date: 2026-12-29, to: 2027-01-02, working: false}          # a range, inclusive
calendars:                            # new base calendars
  - {name: Шестиденка, copy_of: Standard, week: {sat: ["08:00-12:00"]}}
resources:
  - {key: pm, name: Менеджер проєкту, initials: М, group: Управління, standard_rate: 550/h, overtime_rate: 825/h}
  - {key: kit, name: Комплект датчиків, type: material, material_label: компл., standard_rate: 1200,
     cost_per_use: 240000, accrue_at: start}
tasks:
  - {key: start, name: Початок проєкту, milestone: true}
  - name: Визначення вимог            # a task with children is a phase (summary task)
    children:
      - {key: req, name: Збір вимог, duration: 2d, after: start, assign: [pm, "ba 50%"]}
      - {key: sensors, name: Вибір сенсорів, duration: 4.75d, predecessors: ["req SS+2d"], assign: [ioteng, "kit 1"]}
  - {key: m1, name: Проміжний результат 1, milestone: true, after: sensors}
steps: []                             # optional: change sets applied after the build (§5.2)
```

### 4.1 Values

| Kind | Form | Examples |
|---|---|---|
| duration | `<number>[min\|h\|d\|w\|mo][?]`, no unit = days, `?` = estimated | `2d`, `4.75d`, `16h`, `30min`, `1w`, `0d`, `5d?` |
| date/time | `YYYY-MM-DDTHH:MM`, `YYYY-MM-DD HH:MM`, or a day | `2026-10-06T08:00`, `2026-10-06` |
| working hours | `HH:MM-HH:MM`, at most 5 per day; `[]` or `off` = not working | `["08:00-12:00", "13:00-17:00"]` |
| week-day keys | `mon` … `sun`, ranges, lists | `sat`, `mon-fri`, `mon,wed` |
| ref | a `key`, an exact unique name, or `#row` (1-based row in outline order) | `req`, `Збір вимог`, `#3` |
| link | `<ref> [FS\|SS\|FF\|SF][+\|-<lag>]`; a lag in duration units or `%` of the predecessor | `req`, `req SS+2d`, `params FS-1d`, `spec FF`, `b SS+50%` |
| rate | `<amount>[/min\|/h\|/d\|/w\|/mo]`; a bare number is per hour (work) or per unit (material) | `550/h`, `4400/d`, `1200` |
| assignment | `<resource ref> [units]`: work in percent, material by quantity | `pm`, `"ba 50%"`, `"kit 2"` |
| key | one word: letters, digits, `_ . -` | `req`, `t-12`, `кошторис` |

### 4.2 project and calendars

| Field | Notes |
|---|---|
| `project.name`, `project.start` | required |
| `project.manager`, `project.notes` | optional |
| `calendar.name` | the project's base calendar: a built-in (`Standard`, `24 Hours`, `Night Shift`) or a `calendars` name |
| `calendar.hours_per_day` / `hours_per_week` / `days_per_month` | the Calendar Options (what `1d`, `1w`, `1mo` mean) |
| `calendar.week`, `calendar.exceptions` | changes to the project calendar (librelib edits the project's own copy, never the shared built-in) |
| `calendars[]` | `name` (required, not a built-in name), `copy_of` (default Standard), `week`, `exceptions` |
| exception | `date` (required), `to` (range end), `hours` (a short day) or `working: false` (a holiday) |

If resources use the project calendar and it has exceptions, give it a name (a `calendars` entry, then
`calendar: {name: …}`); `examples/lab3.yaml` does this with `П'ятиденка`. The validator warns otherwise (§9).
`calendar.week` and `calendar.exceptions` always edit the project calendar, whichever it is: with `calendar: {name: Office,
exceptions: […]}` they go into "Office". `reset` is for change sets only.

### 4.3 resources

| Field | Notes |
|---|---|
| `key`, `name` | `name` required |
| `type` | `work` (default) or `material` |
| `initials`, `group`, `email`, `notes` | text; initials default to the first letter |
| `material_label` | material only: the unit (`шт.`, `компл.`) |
| `max_units` | work only: `100%` (default), `50%`, `200%` |
| `standard_rate`, `overtime_rate` | see rates; overtime work only |
| `cost_per_use` | number; a material's is charged per unit |
| `accrue_at` | `prorated` (default), `start`, `end` |
| `calendar` | the resource's base calendar (default: the project calendar) |

### 4.4 tasks

| Field | Notes |
|---|---|
| `key`, `name` | `name` required |
| `duration`, `estimated` | leaf tasks; a leaf without a duration gets `1 day?` |
| `milestone` | `true` without a duration = a 0-day milestone; with a duration = "Mark task as milestone" |
| `wbs`, `notes` | text |
| `after` | finish-to-start predecessors (refs) |
| `predecessors` | links in full form; `after` and `predecessors` may be used together |
| `children` | sub-tasks: the task becomes a phase (no duration, milestone or assignments); phases nest and can be linked |
| `assign` | assignments, all at once as in the Assign Resources dialog: the duration stays, work follows |
| `type` | `fixed_units` (default), `fixed_duration`, `fixed_work` |
| `effort_driven` | default `true` |
| `fixed_cost`, `fixed_cost_accrual` | a cost on top of the resources'; accrual `end` (default), `start`, `prorated` |
| `constraint` | §4.5 |
| `deadline` | a day (kept at 17:00 of that day) |

### 4.5 constraints

`constraint: {type: TYPE, date: DATE}` on leaf tasks. Types: `asap` (default), `alap`, `must_start_on`, `must_finish_on`,
`start_no_earlier_than`, `start_no_later_than`, `finish_no_earlier_than`, `finish_no_later_than` (also `mso`, `mfo`,
`snet`, `snlt`, `fnet`, `fnlt`, or the GUI names). All but `asap`/`alap` need a date; a date alone means 08:00 for start
types and 17:00 for finish types. In a change set `{type: asap}` removes a constraint.

## 5. Change sets: apply

A change set changes an existing file. It has the spec's sections, all optional, plus `baseline`, `update_project` and
`steps`. `librelib schema --changes` prints its schema.

```yaml
project: {name: BSMS v2}
calendar:                                   # the project calendar
  name: П'ятиденка                          # switch the project to another calendar
  exceptions: [{date: 2026-10-14, reset: true}, {date: 2026-11-02, working: false}]
calendars: [{name: Шестиденка, copy_of: Standard, week: {sat: 08:00-13:00}}]
resources:
  - {ref: licenses, remove: true}           # delete (its assignments go too)
  - {ref: qa, standard_rate: 420/h}         # change
  - {key: ux, name: UX-дизайнер, standard_rate: 500/h}   # no ref: new
tasks:
  - {ref: Визначення вимог, name: Аналіз вимог}          # rename (ref by key, exact name or #row)
  - {ref: sensors, assign: ["ioteng 50%", "kit 2"]}      # replace the list
  - {ref: docs, add_assign: [ux], remove_assign: [writer], duration: 3d}
  - {ref: dashboard, remove_predecessors: [alerts], add_predecessors: ["m2 SS+1d"]}
  - {ref: spec, after: []}                               # [] clears; an absent list is kept
  - {ref: datamodel, insert_after: points}               # move (with sub-tasks and links)
  - {ref: review, remove: true}                          # delete with sub-tasks, links and assignments
  - name: Етап 5                                         # no ref: a new phase
    insert_before: finish
    children:
      - {ref: itest}                                     # an existing task moves in
      - {key: training, name: Навчання, duration: 2d, after: itest, assign: ux}
```

### 5.1 Rules

- **Entries:** with `ref` an entry changes the item; `{ref: x, remove: true}` deletes it; without `ref` it creates one
  (`name` required). One entry per item.
- **Refs:** a key, `#row` (the row in the file **before** the change set) or a unique exact name; keys of items created
  earlier in the same change set work too. Files made in the GUI have no keys: use names or `#row`, or `dump --add-keys`.
- **Placement:** at most one of `parent`, `insert_before`, `insert_after`. Inside `children` the enclosing task is the
  parent. A new task without placement goes to the end.
- **Lists:** `after`, `predecessors`, `assign` replace the whole list. `add_predecessors` / `remove_predecessors` and
  `add_assign` / `remove_assign` change single entries. Do not mix both forms in one entry.
- **Calendars:** `calendar` edits the project calendar (`name` switches it); `calendars` entries edit a file calendar of
  that name or add a new one. `reset: true` makes an exception day follow the week again.
- **Checking:** the whole change set is checked against the file before anything changes; nothing is written on an
  error. Without `-o` the file is replaced and the old one is kept as `FILE.pod.bak`.

### 5.2 Tracking: baseline, progress, steps (Lab 5)

```yaml
steps:                                             # applied one after another
  - baseline: save                                 # File > Save Baseline (or {action: save, tasks: [a, b]})
  - update_project: {complete_through: 2026-10-12, tasks: [req, params]}   # Tools > Update Project
    tasks:
      - {ref: start, percent_complete: 100}        # milestones are not touched by Update Project
      - {ref: sensors, percent_complete: 50, pause: 1d}
      - {ref: spec, constraint: {type: must_start_on, date: 2026-10-23T08:00}}
```

- Save the baseline **before** entering progress. A change set applies its own sections first, then its `steps` in order,
  so `steps: [{baseline: save}, {…progress…}]` does both in one file.
- `baseline`: `save` / `clear`, or `{action, tasks}` for selected tasks (each with its sub-tasks).
- `update_project`: `{complete_through: DAY, progress: prorated|all_or_nothing, tasks}` or `{reschedule_after: DAY, tasks}`;
  without `tasks` the whole project. Sets the status date.
- Progress fields (change sets only): `percent_complete` (`50`, `50%`), `actual_start`, `actual_finish` (= 100 %),
  `pause: 1d` or `resume: DATETIME` (a split of the remaining work; the task must be in progress, so give
  `percent_complete` in the same entry if it has none yet).
- Order inside one change set: structure and fields → links → recalculation → baseline → Update Project → progress per
  task (actual start, % complete, actual finish, pause) → `steps`.
- A build spec may have `steps` too.

### 5.3 dump

`librelib dump FILE.pod [-o SPEC.yaml] [--add-keys]` writes the inputs of any file (project, calendars, resources, tasks,
links, assignments, constraints, deadlines) as a spec that `build` turns into the same plan. Progress and the baseline
are history, not inputs: they are listed as comments at the top (and on stderr), to be entered again with `steps`.
`--add-keys` gives every row a key (`t<row>`, `r<row>`), which also helps write change sets for a GUI-made file.

## 6. Reading results: show and check

### 6.1 show

`librelib show FILE.pod` with no section prints project, statistics, tasks, resources, assignments and calendars.

| Option | Section |
|---|---|
| `--project` | project information, calendar options |
| `--stats` | Project > Statistics: start, finish, duration, work, cost (current, baseline, actual, remaining) |
| `--tasks` | rows with outline, durations, dates, predecessors, successors (+ resources, work, cost when present) |
| `--resources`, `--assignments` | the resource sheet; who works on what (units, work, cost, dates) |
| `--calendars` | calendars in use: week and exceptions |
| `--critical` | early/late dates, free and total slack, critical rows, negative slack |
| `--usage`, `--task-usage` | timephased work per resource / task; `--by day\|week\|month`, `--from`, `--to` |
| `--costs` | Lab 5 cost table with summary and project rows |
| `--tracking` | % complete, actual dates, baseline vs current dates and variances, constraints, deadlines |

Formats: `table` (default), `md` (paste into a report), `json` (everything, for scripts), `csv` (one section). Dates are
`yyyy-MM-dd HH:mm`, durations and work as ProjectLibre writes them (`4.75 days`, `5 days?`), costs as numbers. Row `ID`s
are ProjectLibre's row numbers (what `#row` refers to). Durations print as ProjectLibre writes them (`3 days`); in a spec write
`3d`. Phase rows of `show --tasks` show ProjectLibre's own Work and Cost fields of a summary task, which read 0 headless;
`--costs` and `--task-usage` have the sums.

### 6.2 check

| Rule | Level |
|---|---|
| `milestones`: fewer than 4 milestones | error |
| `milestone-unlinked`: a milestone not linked (one at the start needs a successor, others a predecessor) | error |
| `finish-milestone`: no linked milestone at the project finish | error |
| `no-predecessor`, `no-successor`: unlinked tasks (a link on a phase counts for its sub-tasks) | warning |
| `negative-slack`, `overallocated` (resource, period, peak, tasks), `missed-deadline`, `progress-without-baseline` | warning |

Exit code 1 on errors, with `--strict` also on warnings. Formats `table`, `md`, `json`.

## 7. Diagrams: render

`librelib render FILE.pod --view VIEW -o OUT.png|OUT.svg [options]`

| View | Lab | Notes |
|---|---|---|
| `gantt` (default) | 1–5 | table + bars, critical path red, resource names after the bars |
| `network` | 2, 4 | PERT; `--box-width 300` for long names, `--zoom -3…2` |
| `wbs` | CW | WBS chart; `--box-width` |
| `resource-sheet` | 3 | the resource table; needs resources |
| `rbs` | 3 | resource breakdown (assigned resources only) |
| `resource-chart` | 4 | histogram per work resource, red above availability; `--resource REF`, `--by` |
| `resource-usage`, `task-usage` | 4 | hours per period as a table; `--by`, `--from/--to`, `--resource` |
| `tracking-gantt` | 5 | current bars over grey baseline bars, % complete; needs a baseline |

Options: `--width 950` splits into A4-landscape pages (`OUT-1.png`, `OUT-2.png`, …; portrait ≈ 620), `--dpi 192` for
sharp printing at the same size, `--scale hours|days|weeks|months|quarters`, `--from/--to` (timeline or usage range),
`--columns name,duration,start,finish,…` (also `resource_names`, `work`, `cost`, `percent_complete`, `total_slack`,
`free_slack`, `critical`, `baseline_start`, `baseline_finish`, `actual_start`, `wbs`, `notes`, …), `--date-format
"dd.MM.yy HH:mm"`. The output prints the page count and size. PNG goes straight into Word/LibreOffice; SVG keeps text.

Page layout: a page repeats the Gantt table only if that leaves at least 200 px of timeline; the tracking Gantt's six
columns are wider than an A4 page, so its pages after the first show bars only. For fewer pages use `--scale weeks`,
fewer `--columns` (e.g. `name,duration,start,finish`) or `--width` 1400 and scale the image down in the report. Sizes
are printed in 96-dpi pixels; with `--dpi 192` the PNG has twice as many. Dates follow `--date-format`; currency and
other cell formats are ProjectLibre's en_US ones (`$550.00/hour`), because librelib always runs ProjectLibre in en_US
(for stable parsing). In tables made with `show -f md` costs are plain numbers.

## 8. Errors and how to fix them

Problems name their place in the file. Parse problems (unknown field, wrong type) come one at a time; the checks after
parsing report everything they find, phase by phase, so fix and re-run until `--dry-run` is clean.

| Message (abridged) | Fix |
|---|---|
| `tasks[3].children[0]: unknown field 'durration' (allowed: …)` | a typo; the allowed names are listed |
| `tasks[0].duration: bad duration "2x"` | use `2d`, `16h`, `1w`, `5d?` (§4.1) |
| `project.start: required, e.g. 2026-10-06T08:00` | add the field |
| `tasks[1].after: unknown task "zz"` | a ref must be a key, an exact unique name or `#row` |
| `tasks[1].assign[0]: a work resource is assigned in percent, e.g. "dev 50%"` | work units in %, material by quantity (`kit 2`) |
| `tasks[0].ref: unknown task "zz" (not a key, an exact name or #row of the file, …)` | `show FILE.pod --tasks` lists keys, names and rows; or `dump --add-keys` |
| `tasks[2].name: required for a new task (to change one, give ref)` | an entry without `ref` creates a task |
| `tasks[0].after: after/predecessors replace all links; do not combine them with add_predecessors …` | use one form per entry |
| `tasks[0].pause: a pause splits the remaining work of a task in progress; … would be 0% complete` | give `percent_complete` in the same entry |
| `tasks[0].after: ProjectLibre rejected the value: … circular dependency …` | remove the link that closes the loop |
| `baseline: expected save or clear` | `baseline: save` or `{action: save, tasks: [...]}` |
| warning: a named calendar nothing uses | ProjectLibre saves only calendars the project, a task or a resource uses |
| warning: resources use an edited built-in project calendar | name the calendar (§4.2, §9) |
| `render: the resource-sheet view needs resources` (exit 2) | the file has none; add resources first |
| `render: the tracking-gantt view draws the baseline, and the file has none` (exit 2) | apply `baseline: save` first |
| `check`: `the project has 0 milestones; the labs ask for at least 4` | add milestones and link them (§6.2) |
| `ProjectLibre 1.9.x not found` (exit 2) | install it, or set `LIBRELIB_PROJECTLIBRE_HOME` / `--projectlibre` |
| `JAVA_HOME is not set and no 'java' command could be found` | export `JAVA_HOME` (§1) |

## 9. ProjectLibre behaviours to know

librelib keeps ProjectLibre's results as the GUI shows them. Some of them surprise people:

- **Unlinked tasks start at the project start.** In Lab 1 (no links) every task starts on day one.
- **Assigning keeps the duration** (Assign Resources dialog): 2 days with two people at 100 % = 2 × 16 h of work.
- **A material's cost per use is charged per unit** (`kit 3` with cost per use 300 adds 900); a bare rate of a work
  resource means per hour.
- **Resource calendars are re-linked by name** when the GUI opens a file: if resources use an edited built-in calendar
  ("Standard" with holidays), the GUI gives them the unedited built-in. Use a named calendar for the project.
- **Update Project skips 0-day milestones** (also in the GUI): mark them with `percent_complete: 100`.
- **Constraint dates are stored as the next working instant**: a Must Finish On 17:00 shows as 08:00 the next working
  day (the same schedule).
- **A pause is a split**: the task's work stays, its duration counts the whole span including the gap, and a material
  assignment's cost is prorated over the span (`examples/lab5_pause_changes.yaml`).
- **Constraints win over links**: a Finish No Later Than earlier than the links allow moves the task to its date; the
  predecessors then show negative slack.
- **Weekly usage can hide a short conflict**; over-allocation is always computed day by day (`show --usage` "Peak").
- **The GUI's own Tracking Gantt is broken in ProjectLibre 1.9.8** (its bar style set "Tracking" is missing, so the
  chart part does not paint). `librelib render --view tracking-gantt` draws it with the standard bar styles.

More detail: `docs/architecture.md` (§7 spec format, §8 read side, §9 diagrams) and `docs/decisions.md`.
