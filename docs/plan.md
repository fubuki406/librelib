# librelib — implementation plan

Updated 2026-12-06 after the user's decisions: Java instead of Python, Windows **and** Linux,
no XML fallback, keys stored in Text30, **diagrams in scope**, and coverage of everything in the labs
plus tightly related features (`research/lab-requirements.md`).

Every milestone ends with:
- a runnable example in `examples/`;
- engine tests that re-open the output in a **new JVM**;
- the suite passing on Windows and in the Linux container;
- the GUI check: since M1 automated (`GuiMatchTest`, D29). The Linux container opens each example in the real
  ProjectLibre GUI and compares its task table with `librelib show`. Add every new example to that test.

Sizes: S ≈ half a day, M ≈ 1–2 days, L ≈ 3+ days of agent work.

## M0. Foundation (M)
- Install Temurin **JDK 21** (Windows: `winget install EclipseAdoptium.Temurin.21.JDK`; Linux: package manager).
- Gradle project (Kotlin DSL, wrapper) at the repo root; deps: picocli, Jackson (+YAML), JUnit 5, AssertJ;
  `compileOnly` ProjectLibre jar via locator or `-PprojectlibreJar`.
- `boot`: `ProjectLibreLocator` (Windows + Linux layouts, env override, `PATH` launcher), `RuntimeSetup`
  (headless/UTC/en_US), child class loader; launchers via `installDist`.
- `engine.PodSession` (new/open/save, void-row handling, master/local flags), `Fields`, `Times`: port the POC.
- `librelib doctor`; JUnit tag `engine` with auto-skip; helper that re-opens a file in a new JVM.
- `docker/linux-test`: Ubuntu + Temurin 21 + `projectlibre_1.9.8_amd64.deb` + DejaVu fonts; runs `./gradlew test`.
  Record the real Linux install paths in `architecture.md` §5.
- `.gitignore`; `git init` (user's call).
- **Done when:** `librelib doctor` passes on Windows and in the container; an engine test reads the course work `.pod` (23 tasks).
- **Status (2026-12-06): done**, except the two items that are the user's call: `git init`, and the manual GUI check
  of `build/gui-check/m0-sample.pod` (written by the engine tests: 5 tasks, a phase with 2 children, 2 milestones,
  finish 2026-10-13 15:00).
  - Windows 11 (Temurin 21.0.13, ProjectLibre 1.9.8): 25/25 tests, `doctor` OK.
  - Linux container (Ubuntu 24.04, `.deb` 1.9.8): 25/25 tests (0 skipped), `doctor` OK. Paths in `architecture.md` §5.
  - Engine tests: new project → save → re-open in a fresh JVM (names, outline levels, links with lag, dates);
    course work file read in-process and in a fresh JVM (23 tasks, 13 resources, finish 2026-12-21 15:00);
    course work open → save → re-open gives identical task lines; `.bak` on overwrite; non-`.pod`/XML/truncated files rejected.
  - Not an example in `examples/` yet: M0 has no spec format. The runnable "example" is `librelib doctor` and
    `librelib info <file.pod>`.

## M1. Lab 1: project, calendars, tasks, milestones (M)
- Spec records + YAML I/O + validation: project, calendar options (h/day, h/week, days/month),
  week-day overrides, exceptions, named base calendars; tasks (outline, duration, estimated, milestones, notes).
- `build`; Text30 key persistence; check that calendar options persist per file (`CalendarOption`).
- Read side v1: statistics, tasks, calendars; `show --format table|md|json|csv`.
- **Done when:** `examples/lab1.yaml` → expected snapshot; the file opens in the GUI with all rows; a custom calendar
  with working Saturday mornings schedules correctly.
- **Status (2026-12-06): done**, including the GUI check.
  - The user opened `m1-lab1.pod` and `m1-saturday.pod` in the Windows GUI. Everything matched `librelib show`:
    all Lab 1 tasks start 06.10 08:00 (no links in Lab 1), row 10 ends 21.10 09:00 and sets the project finish,
    and the unlinked final milestone stays at 06.10. "Аналіз" ends at 13:00.
  - The user then asked for all checks, including GUI ↔ librelib, to be automated. `GuiMatchTest` (D29) opens
    the two examples, the three test specs and the course work file in the real GUI under Xvfb. It compares every
    row's name, duration, start, finish and predecessors, plus the project calendar and options: 6/6 match.
  - Windows 11: 56/56 tests passed, the GUI test class skipped by design. Linux container with `-PguiCheck`: 62/62
    (56 + 6 GUI cases), 0 skipped. Golden snapshots are identical on both; `doctor` OK.
  - `librelib build SPEC -o OUT.pod [--dry-run]` and `librelib show FILE.pod [--project|--stats|--tasks|--calendars]
    [-f table|md|json|csv] [-o FILE]`; the hidden `info` is gone (D28).
  - Spec: project info, calendar options, project calendar (built-in or named), week-day overrides, exceptions
    (single days and ranges), named base calendars (`copy_of`), tasks with outline, keys, WBS, notes, durations,
    estimated, milestones; validation with paths (D26). Links came early (D23).
  - Verified: Text30 keys persist (D15); calendar options persist per file, but only with the GUI-mode flag at save
    time (D24); built-in calendars are never edited (D25); Saturday mornings are used by the scheduler
    (`examples/lab1_saturday_calendar.yaml`); the course work statistics read back as the GUI shows them
    (cost 640 100, baseline 496 340, actual 160 650) and its imported-calendar artifacts are flagged.
  - Examples: `examples/lab1.yaml` (BSMS, as Lab 1 asks: flat task list, 4 milestones, estimates, short day and
    holiday), `examples/lab1_saturday_calendar.yaml` (new calendar with Saturday mornings, assigned to the project).
  - Not done (by choice): backward scheduling from a finish date, task calendars (no lab needs them yet).
    Lab 1's "adjust task dates" is a start constraint, planned with the constraints in M7.

## M2. Lab 2: links and phases (S)
- FS/SS/FF/SF with lag/lead (`after`, `predecessors`); nested summary tasks; successors in the snapshot.
- `check`: ≥ 4 milestones, each milestone linked, tasks without predecessors/successors.
- **Done when:** for the same inputs, the Lab 2 example reproduces the course work dates (`9SS+2d`, `14FF`, `4FS-1d`).
- **Status (2026-12-06): done**, including the automated GUI check.
  - `examples/lab2.yaml`: the Lab 1 plan plus the course work's four phases and its links (FS, `params FS-1d`,
    `arch SS+2d`, `points SS+3d`, `gateway FF`, `alerts SS+2d`, `review FF`); every milestone linked; `check` is clean.
  - Course work reproduction (D32): with the same inputs, all 23 rows have the course work's names, outline,
    predecessors and successors. Dates are compared with the course work's baseline, because the file is past Lab 5.
    22 rows match exactly, including `4FS-1d` (12.10 08:00), `9SS+2d` (26.10 15:00), `14FF` (19.11 10:00) and the
    finish (18.12 15:00). Row 10's baseline needs 30.10 off, unlike the rest of the file, so it is asserted and
    explained separately. Why "same inputs" drops the Lab 1 exceptions: the course work's tasks follow their
    resources' calendars, which have none (`research/feasibility.md` §4).
  - `librelib check FILE.pod [-f table|md|json] [--strict] [-o FILE]` (D30): errors for fewer than 4 milestones,
    unlinked milestones and no linked milestone at the project finish (exit 1); warnings for tasks without
    predecessors or successors (exit 1 only with `--strict`). Links on a phase count for its sub-tasks.
  - Snapshot: successors (D31); lags as a share of the predecessor (`SS+50%`). SF, lags in hours and weeks, links from
    and to phases, and a phase inside a phase are tested in `src/test/resources/specs/link_types.yaml`.
  - Windows 11: 67 tests, 0 failures (the GUI class is skipped on Windows by design). Linux container with
    `-PguiCheck`: 74/74 (66 + 8 GUI cases, lab2 and link_types new), 0 skipped; golden snapshots identical; `doctor` OK.
    Screenshots checked: phases, nested phases, link arrows and the critical path look as expected.

## M3. Diagrams v1: Gantt and network (M)
- `render`: `gantt` (fix empty table cells in offline rendering: field array/columns, fonts), `network` (PERT),
  `wbs`; PNG + SVG; `--columns`, `--from/--to`, `--scale`, `--width` with page splitting.
- **Done when:** Lab 1/2 Gantt and network images are readable at report size (names, dates, links, critical colouring)
  on Windows and Linux.
- **Status (2026-12-06): done**, including the GUI check.
  - `librelib render FILE.pod [--view gantt|network|wbs] -o OUT.png|OUT.svg` with `--columns`, `--from/--to`,
    `--scale hours|days|weeks|months|quarters`, `--zoom`, `--box-width`, `--width` (pages), `--dpi`,
    `--date-format` (`architecture.md` §9, D33–D38).
  - The empty Gantt cells of the M0 spike: the cell text colour is `null` and Swing used the Graphics' current
    colour (white). Painting with a black Graphics fixes it (D33); the table is ProjectLibre's own.
  - Readable at report size: Gantt column widths fit the content (full Ukrainian names), the timeline is trimmed
    to the project and leaves room for bar labels, `--width 950` gives A4-landscape pages with the table repeated,
    network pages are cut between boxes, `--dpi 192` sharpens without changing the printed size.
  - GUI check (Linux, `-PguiCheck`): the GUI's Gantt, Network and WBS views of all 8 GUI examples were screenshotted
    next to `librelib render` images and compared by eye (D38). Lab 2: same rows, durations, dates, predecessors,
    bars, link routing, milestone labels and critical colouring (row 10 non-critical, blue); same PERT layout,
    shapes and fields; same WBS tree. Differences are ProjectLibre's print style (lighter bar fill) and the
    Indicators column, which librelib leaves out.
  - Tests: `PagesTest` (9, unit), `RenderEngineTest` (9: Lab 1, Lab 2, course work; SVG text, PNG pixels, pages,
    dpi), a CLI test in a fresh JVM. Windows 11: 86 tests, 0 failures (GUI class skipped by design). Linux container
    with `-PguiCheck`: 94/94 (86 + 8 GUI cases), 0 skipped; `doctor` OK.
  - Not done (by choice): RBS (needs resources, M4), filtering summary tasks out of the network (the GUI shows them
    too), vertical page splitting (the lab plans fit one page height).

## M4. Lab 3: resources and assignments (M)
- Resource sheet: work/material, initials, group, max units, std/overtime rate, cost per use, accrue at,
  material label, resource calendar.
- Assignments with units / quantity; task type and effort-driven (needed to "change units without changing
  duration"); costs and work in the snapshot; `show --resources --assignments`; `render --view resource-sheet`.
- **Done when:** with the course work's rates, its task costs are reproduced (task 3 = 16 480, task 9 = 36 400) and the
  Gantt shows resource names next to bars.
- **Status (2026-12-06): done**, including the GUI check.
  - Spec: `resources:` with every resource-sheet field, and `assign`, `type`, `effort_driven`, `fixed_cost`,
    `fixed_cost_accrual` on tasks (`architecture.md` §7.1, D39). Assignments follow the Assign Resources dialog: all
    of a task's resources at once, the duration kept. Resources default to the project calendar (D40).
  - Read side: tasks with type, work, cost, resource names; `resources` and `assignments` sections;
    `show --resources --assignments` (D41). Diagrams: `render --view resource-sheet` and `--view rbs` (D42).
  - Example `examples/lab3.yaml`: the Lab 2 plan with 13 resources and the course work's assignments. Same dates
    as Lab 2; task 3 = 16 480, task 9 = 36 400; every task's cost, work and resource names and the whole resource
    sheet equal the course work's, except row 5, which matches its baseline (38 h, 260 900) because Lab 5 later
    extended it by 8 h (D32). Total 635 700 = 640 100 − 8 h × 550.
  - Found on the way (`research/feasibility.md` §4): ProjectLibre re-links resource calendars by name when it
    reads a file, so an edited built-in project calendar loses its exceptions for resources in the GUI (validator
    warning, D40); a bare rate is per millisecond; a material's cost per use is charged per unit.
  - GUI check (Linux, `-PguiCheck`): lab3 and `specs/resources.yaml` added (10 cases). Same Resource Names column;
    the GUI's Resources view equals librelib's resource sheet cell by cell (type, e-mail, label, initials, group,
    max units, rates, cost per use, accrue at, base calendar); the project the GUI loaded has the same work and
    cost per task and per resource, and each resource's calendar has the same exceptions. Screenshots of the GUI's
    Gantt, Resources and RBS views next to `librelib render`'s gantt, resource-sheet and rbs were compared by
    eye: same rows, bar labels and values; the RBS leaves out the unassigned resource in both.
  - Tests: Windows 11: 104 tests, 0 failures (GUI class skipped by design). Linux container with `-PguiCheck`:
    113/113 (103 + 10 GUI cases), 0 skipped; `doctor` OK. Golden snapshots of lab1, lab1_saturday_calendar and
    lab2 gained only the new fields (no value changed); `expected/lab3.json` is new.

## M5. Editing existing files: `apply` and `dump` (M)
- Change sets by `ref`: create / update / remove tasks, resources, links, assignments, calendar entries;
  insert before trailing blank rows; `.bak` backup.
- `dump` any `.pod` → spec (inputs only); round-trip test on the course work file.
- **Done when:** Lab 1 file + `examples/lab2_changes.yaml` → Lab 2 file, and Lab 2 + `lab3_changes.yaml` → Lab 3;
  dump → build of the course work reproduces its schedule and costs.
- **Status (2026-12-06): done**, including the GUI check.
  - `librelib apply FILE.pod CHANGES.yaml [-o] [--no-backup] [--dry-run]` (`architecture.md` §7.2, D43): create,
    change, move and delete tasks; create, change and delete resources; replace or add/remove assignments (with new
    units) and links; project information; calendar options, week days and exceptions (`reset: true`), new calendars
    and a switch of the project calendar. Refs by key, `#row` or exact name, so GUI-made files work. The whole change
    set is validated first against the file (`ChangeValidator`, every problem with its path; nothing written then).
    In place with `.bak`, or `-o`.
  - `librelib dump FILE.pod [-o] [--add-keys]` (§7.3, D49): inputs only, as YAML (`SpecWriter`); what a spec cannot
    carry yet is listed as comments and on stderr.
  - Acceptance: Lab 1 + `examples/lab2_changes.yaml` is exactly the golden Lab 2 snapshot, Lab 2 +
    `lab3_changes.yaml` exactly Lab 3. lab1/saturday/lab2/lab3 dump → build give their golden snapshots and the
    feature specs identical ones. The course work's dump → build gives the same dates (finish 2026-12-21 15:00),
    work, costs (640 100), links, resources and assignments. Rows 2 and 5 show other durations because the original
    counted them with the XML import's shifted exception copies, which a spec cannot hold (D47).
  - Found on the way (`research/feasibility.md` §4): `NodeModel.move` deletes links (D44); deleted resources and
    tasks leave assignments behind; the resource sheet has blank rows too; assignment units are read-only as a field;
    calendar edits do not reach resource and assignment calendars in the session; files open differently depending
    on what the JVM read before; material resources' calendars move dates (D46). All handled; after `apply` the
    session equals the re-opened file (D48, asserted).
  - GUI check (Linux, `-PguiCheck`): 5 new cases (Lab 2 and Lab 3 applied, `changes/edits.yaml`, the course work
    edited by name/#row, the course work dumped and rebuilt), 15 in all. Screenshots compared by eye: same rows,
    durations, bars, resource names and resource sheet as `librelib render`.
  - Tests: Windows 11: 138 tests, 0 failures (GUI class skipped by design). Linux container with `-PguiCheck`:
    152/152 (137 + 15 GUI cases), 0 skipped; `doctor` OK. No golden snapshot changed.

## M6. Lab 4: analysis and resource views (M)
- Critical path, total/free slack, negative slack; predecessor/successor listing.
- Usage series (timephased work per resource per day/week/month); over-allocation detection with periods and peak %;
  `show --usage`; `check` reports over-allocations.
- Diagrams: `resource-chart` (histogram: load vs max units), `task-usage` / `resource-usage` tables.
- **Done when:** the course work file shows the documented Інженер IoT conflict (≈ 200 % in mid-November), the 174 h
  total, and a histogram image of it.
- **Status (2026-12-06): done**, including the GUI check.
  - Critical path and slack (D50): every task row has `critical`, `total_slack`, `free_slack` and the early/late dates;
    `show --critical` adds a summary (critical rows, tasks with slack, negative slack); `check` warns on negative slack.
    ProjectLibre honours a constraint over the links, so the negative slack appears on the predecessors (tested with a
    Finish No Later Than).
  - Timephased work (D51): `show --usage` (Resource Usage: hours per period per work resource and assignment, peak
    load, `!` where over, then the over-allocations), `--task-usage`, `--by day|week|month`, `--from/--to`; JSON
    `usage`, CSV. Available hours = max units × the resource's calendar. Material resources are left out; a task without
    resources keeps its work (ProjectLibre's default assignment), as in the GUI.
  - Over-allocation (D52): checked day by day (hourly where two assignments overlap), merged into periods with days,
    peak, work/available and tasks; `check` reports each as a warning (`--strict` fails).
  - Diagrams (D53): `render --view resource-chart` (histogram: hours, red above availability, availability line),
    `resource-usage`, `task-usage`; `--by`, `--resource`, `--from/--to`; `--width` pages by periods, each page a whole
    chart or table.
  - Acceptance (D54): the course work file gives its table 3.6 for all 10 people (Інженер IoT 0/40/6/26/22/26/40/14 =
    174 h) and row 10's 4 days of free and total slack (all other tasks 0). It has no over-allocation, because the
    course work had already hired «Інженер IoT (шлюз)»; with `changes/coursework_conflict.yaml` (row 14 back on
    Інженер IoT) it shows the documented conflict: 200 % from 2026-11-13 to 2026-11-24 (8 days, 118 h for 64 h), 80 h
    in the week of 16.11, 230 h in all, and the histogram (`render --view resource-chart --resource "Інженер IoT"`)
    has the red bars there.
  - Examples: `examples/lab4_changes.yaml` (Lab 3 → the conflict, 222 h, 119 h for 64 h), `lab4_fix_engineer_changes.yaml`
    (a second engineer: exactly the Lab 3 file again) and `lab4_fix_delay_changes.yaml` (the gateway after the control
    points: no conflict, finish 2026-12-30 instead of 12-21): the two ways out Lab 4 asks for.
  - GUI check (Linux, `-PguiCheck`): 3 new cases (lab4, lab4_fix_delay, coursework_conflict), 18 in all. For every file
    with resources the probe now reads the GUI's own Resource Usage and Task Usage views, the left table and the time
    grid, and the test compares every work resource, task and assignment row **day by day** with `librelib show
    --usage --task-usage` (the GUI's day columns start at midnight UTC, as librelib's), plus the Work column. Screenshots
    of the GUI's Resource Usage, Task Usage and Histogram (busiest resource selected, zoomed to weeks) sit next to
    `librelib render`'s `resource-usage`, `task-usage` and `resource-chart`. The comparison found one real difference,
    now fixed: tasks without resources (D51).
  - Tests: `UsageEngineTest` (table 3.6, slack, the conflict, the Lab 4 examples with a golden `expected/lab4_usage.json`
    and new-JVM re-opens, negative slack, CLI), `UsageTest` and `UsageDiagramsTest` (unit), 2 new `RenderEngineTest`
    cases. Golden snapshots lab1, saturday, lab2, lab3 gained only the slack fields (no value changed). The SVG check
    in `RenderEngineTest` no longer downloads the SVG DTD (it failed with HTTP 429 under load).
    Windows 11: 158 tests, 0 failures (the GUI class skipped by design). Linux container with `-PguiCheck`: 175 tests, 0 failures, 0 skipped
    (GuiMatchTest 18 of 18, usage compared day by day). The chart's title and legend wrap on narrow pages (added
    after these runs; the render tests pass again on Windows).
  - Not done (by choice): levelling (ProjectLibre's own is out of scope, `plan.md` "Not planned"), cost per period in
    the usage views, peak units and the over-allocated flag on the resource sheet (`show --usage` has them).

## M7. Lab 5: tracking (M)
- `steps`/`apply`: baseline save/clear (all or selected tasks); % complete; actual start/finish;
  Update Project "complete through date"; pause = stop/resume split; constraints (8 types) with date.
- Cost view: cost, actual, remaining, baseline, variance, work, % complete (`show --costs`);
  `render --view tracking-gantt` with baseline bars.
- **Done when:** the Lab 5 flow (baseline → progress → 50 % + pause → Must Start On) reproduces the course work's
  values (sensors task 46 h / 265 300 vs baseline 260 900; project actual cost 160 650).
- **Status (2026-12-06): implemented, GUI check run; the final Linux re-run after its fixes is still to do.**
  - Spec (D55): change sets and build specs take `steps`; change sets take `baseline` (save/clear, all or selected
    tasks), `update_project` (complete through a day, prorated or 0 %/100 %; or reschedule after a day; all or selected
    tasks); tasks take `constraint` (8 types, date rules), `deadline`, and in change sets `percent_complete`,
    `actual_start`, `actual_finish`, `pause`/`resume` (ProjectLibre's split). All validated before ProjectLibre sees
    them; problems in a step carry `steps[i].…`.
  - Acceptance (D56): Lab 3 + `examples/lab5_changes.yaml` gives sensors 46 h / 265 300 against a baseline of 260 900
    (+4 400), actual 132 650, project actual cost 160 650 (baseline 635 700, cost 640 100). The course work lengthened
    the task; `examples/lab5_pause_changes.yaml` shows a real pause (38 h; 219 160.87 because of ProjectLibre's
    material proration). Dates are a working day later than the course report's because lab3.yaml's resources follow
    the Lab 1 exceptions (D32, D46).
  - ProjectLibre behaviours found and handled (D57): Update Project skips milestones and summary rows; constraint dates
    become the next working instant; an unset status date reads as "today"; summary cost fields read 0.
  - Read side (D58): task `constraint`, `constraint_date`, `deadline`, `progress`, `baseline`; project `status_date`;
    `show --costs`, `show --tracking`; `check`: `missed-deadline`, `progress-without-baseline`. Earlier golden snapshots
    unchanged; new `expected/lab5.json`.
  - Diagrams (D59): `render --view tracking-gantt` (baseline bars, % complete and baseline columns; exit 2 without a
    baseline). `dump` writes constraints and deadlines (D60).
  - Tests: `TrackingEngineTest` (7, new-JVM re-opens, session = file), validator/parser unit tests, constraints
    round trip in `DumpEngineTest`. Windows 11: 170 tests, 0 failures before the last CLI test was added;
    `TrackingEngineTest` 7 of 7 after it.
  - GUI check: 4 new `GuiMatchTest` cases (lab5, lab5_pause, constraints, tracking_steps) compare progress, baseline,
    constraints and deadlines of the GUI-loaded project and the GUI's Tracking Gantt table. The Linux run (GUI tests
    only, 22 cases) found: ProjectLibre 1.9.8's own Tracking Gantt cannot paint (missing bar style set; the probe now
    defines it, D61); a summary task's % complete is rolled up over assignments in the GUI (57 % for the Lab 5 phase,
    librelib read 53 %; fixed in `Extractor` and the renderers, D61; the course work's Lab 5 report also shows 57 %); and
    money compared beyond the GUI's cents (test fixed). 17 of 22 passed then; the 5 failures were these causes. The
    screenshots of the Tracking Gantt were compared by eye with `render --view tracking-gantt`: same bars, progress,
    baseline bars, links and milestones. After the fixes: Windows 11 197 tests, 0 failures (GUI class skipped by design),
    golden `expected/lab5.json` changed only in row 2 (57 %, actual/remaining duration). **The full Linux re-run with
    `-PguiCheck` after the fixes was stopped twice by the host running low on memory** and has to be repeated.

## M8. AI ergonomics and docs (S)
- `librelib schema`; complete `examples/` (lab1 … lab5, plus change sets); `docs/usage.md`
  (workflow, spec reference, rendering, common errors); a Claude Code skill or CLAUDE.md snippet pointing at it.
- **Done when:** a fresh agent session builds the Lab 1–5 files and their report diagrams from the docs alone.
- **Status (2026-12-06): done, except the Linux run shared with M7.**
  - `librelib schema [--changes] [-o FILE]` (D62): JSON Schema 2020-12 generated from the spec records, every field
    described; all examples and test specs validate against it (`SchemaExporterTest`, 25 cases; CLI test in a fresh JVM).
  - `docs/usage.md` (setup, the loop, Labs 1–6 with what goes into each report, spec and change-set reference, show,
    check, render, error messages with fixes, ProjectLibre behaviours); `README.md`; `CLAUDE.md`; the skill
    `.claude/skills/librelib/SKILL.md` (D63). CLI help tidied (`check`, `show`, `dump`, `schema`). `examples/` already
    had Labs 1–5 and their change sets.
  - Acceptance: a fresh agent limited to README, `docs/usage.md`, `examples/` and the CLI's help and schema built the Lab 1,
    2, 3, 4 (conflict and both fixes), 5 (and the pause) files, the Lab 6 statistics and every report diagram and table,
    all commands exit 0 (Lab 1's expected `check` errors aside), and wrote a plan of its own (3 phases, 4 linked
    milestones, an SS lag, work and material resources, a holiday) that built and checked clean on the first try, plus a
    tracking change set. Its doc findings were fixed in `docs/usage.md` (Lab 5's starting file, report material per lab,
    page layout, en_US formats, where calendar exceptions go, duration text vs spec syntax).
  - Open findings from that run, not fixed in M8: `show --tasks` shows 0 work/cost on phase rows (ProjectLibre's summary
    fields headless; `--costs` has the sums); Statistics baseline work higher than the plan's work when saved, and an
    actual finish while the project is unfinished; `negative-slack` warnings on completed tasks with a message about
    constraints they do not have; `render --help` does not list `baseline_*` columns; ANSI codes in help when not on a
    terminal; a link written `a SS 1d` is reported as an unknown task rather than bad link syntax. (A phase's actual start
    later than its sub-tasks' is ProjectLibre's own: the GUI's Tracking Gantt shows the same.)
  - Git: `git init -b main`, everything staged (D64); no commit (no git identity on this machine).

## Order
M0 → M1 → M2 → M3 → M4 → M5 → (M6 ∥ M7) → M8.
Diagrams come early (M3) because every lab report needs a Gantt chart. Editing (M5) comes before analysis and tracking
because those labs modify the previous lab's file.

## Not planned
Subprojects/portfolios, server features, MPP/MPX/XML import/export, filters/groups/view configuration,
automatic levelling, recurring tasks, timesheets, macOS, an MCP server (could wrap the library later).

## Main risks
| Risk | Mitigation |
|---|---|
| Internal ProjectLibre API changes in a new version | adapter packages `engine`/`render`; version check in `doctor`; pinned 1.9.x; engine tests catch breakage at compile and test time |
| Hidden GUI-only state (like the blank rows) | always re-open in a new JVM; GUI check every milestone |
| Linux install layout or fonts differ | Docker test image with the official `.deb`; locator configurable via env/option |
| Unknown APIs: split/resume, Update Project, timephased usage, offline Gantt table cells | time-boxed spikes at the start of M3, M6, M7; if offline Gantt cells cannot be fixed, draw the table part ourselves next to ProjectLibre's bars |
| Rendering differs from the GUI (fonts, scale) | allow font/scale options; compare against GUI screenshots |
