# librelib examples

Runnable specs and change sets: each one is built (or applied) by an engine test and compared with a golden
snapshot (`src/test/resources/expected/`), so they always work with the current code. How to use them, lab by lab, and
the spec and change-set reference: `docs/usage.md`; `librelib schema` (and `--changes`) prints every field. The design
behind the format is in `docs/architecture.md` §7.

| File | Lab | Shows |
|---|---|---|
| `lab1.yaml` | 1 | project information, calendar options (8 h/day, 40 h/week, 20 days/month), a short day and a holiday, a flat task list with durations and estimates, four milestones, keys |
| `lab1_saturday_calendar.yaml` | 1 (optional part) | a new base calendar with working Saturday mornings assigned to the project, a range of non-working days, a phase, links |
| `lab2.yaml` | 2 | the Lab 1 plan with four phases and links: finish-to-start, start-to-start with a lag (`arch SS+2d`), finish-to-finish (`gateway FF`), a lead (`params FS-1d`); every milestone linked, as Lab 2 asks. The course work's links; with the course work's calendar it gives the course work's planned (baseline) dates, see the file's header |
| `lab3.yaml` | 3 | the Lab 2 plan with the resource sheet (10 people with groups, rates and overtime rates; 3 material resources with a cost per use) and assignments (`[pm, ba]`, `[ioteng, kit 1]`). The dates stay those of Lab 2; the task costs are the course work's (task 3 = 16 480, task 9 = 36 400). The project calendar is named (`П'ятиденка`) so that the resources keep its holidays in the GUI |
| `lab2_changes.yaml` | 1 → 2 | a change set: applied to the Lab 1 file it gives exactly the Lab 2 file. Adds the four phases, moves the tasks into them (`children` with `ref`, `insert_before`) and links them |
| `lab3_changes.yaml` | 2 → 3 | a change set: applied to the Lab 2 file it gives exactly the Lab 3 file. Adds the named calendar and switches the project to it, adds the 13 resources, assigns them (`assign`) |
| `lab4_changes.yaml` | 3 → 4 | a change set that creates the Lab 4 problem: applied to the Lab 3 file, the gateway goes to «Інженер IoT», who is deploying the control points at the same time, and the second engineer leaves the resource sheet. Інженер IoT is over-allocated (200 %) from 2026-11-13 to 2026-11-24; the dates do not change |
| `lab4_fix_engineer_changes.yaml` | 4 | fix 1, an additional resource: applied to the Lab 4 file, a second IoT engineer takes the gateway. The result is exactly the Lab 3 file |
| `lab4_fix_delay_changes.yaml` | 4 | fix 2, rescheduling: applied to the Lab 4 file, the gateway waits for the control points (finish-to-start). No over-allocation, no new resource, but the project finishes 7 working days later (2026-12-30) |
| `lab5_changes.yaml` | 3 → 5 | tracking, as `steps`: Save Baseline, then progress (Update Project through 2026-10-12 for two tasks, the start milestone 100 %, the sensors task 50 % and one day longer as the course work did it) and a Must Start On constraint. Reproduces the course work's values: sensors 46 h / 265 300 against a baseline of 260 900, project actual cost 160 650 |
| `lab5_pause_changes.yaml` | 3 → 5 | the same with a real pause (`pause: 1d`, ProjectLibre's split): the work stays 38 h, the task ends a working day later; the cost changes because of how ProjectLibre prorates the material kit (D56) |

```sh
librelib build examples/lab1.yaml -o out/BSMS_lab1.pod      # Windows: librelib.bat
librelib show out/BSMS_lab1.pod                              # project, statistics, tasks, calendars
librelib show out/BSMS_lab1.pod --tasks -f md -o tasks.md    # a Markdown table for the report
librelib show out/BSMS_lab1.pod -f json                      # everything, for scripts and AI agents

librelib build examples/lab2.yaml -o out/BSMS_lab2.pod
librelib show out/BSMS_lab2.pod --tasks                      # with predecessors and successors
librelib check out/BSMS_lab2.pod                             # lab rules: milestones, links (exit 1 on errors)

librelib build examples/lab3.yaml -o out/BSMS_lab3.pod
librelib show out/BSMS_lab3.pod --resources                  # the resource sheet with work and cost
librelib show out/BSMS_lab3.pod --assignments -f md          # who works on what: units, work, cost
librelib show out/BSMS_lab3.pod --tasks                      # tasks with resource names, work and cost
```

Editing existing files (M5): `apply` changes a file with a change set, `dump` turns any file into a spec.

```sh
librelib apply out/BSMS_lab1.pod examples/lab2_changes.yaml --dry-run   # check only, nothing written
librelib apply out/BSMS_lab1.pod examples/lab2_changes.yaml             # in place, old file kept as .pod.bak
librelib apply out/BSMS_lab2.pod examples/lab3_changes.yaml -o out/BSMS_lab3b.pod   # to another file

librelib dump coursework.pod -o out/cw.yaml                  # inputs only; what is left out is listed on top
librelib dump coursework.pod -o out/cw.yaml --add-keys       # every task and resource gets a key (t1, r1, …)
librelib build out/cw.yaml -o out/cw.pod                     # the same plan again
```

A change set refers to tasks and resources by key, `#row` (the row before the change set) or exact name, so files
made in the GUI can be edited too:

```yaml
tasks:
  - {ref: Підготовка документації та демонстрації, remove: true}
  - {name: Резерв часу, insert_before: Завершення проєкту, duration: 2d, after: ['#21']}
  - {ref: Завершення проєкту, after: [Резерв часу]}
```

Diagrams for the report (M3), drawn by ProjectLibre's own print renderer:

```sh
librelib render out/BSMS_lab2.pod -o out/gantt.png                       # Gantt: table + bars, critical in red
librelib render out/BSMS_lab2.pod -o out/gantt.png --width 950 --dpi 192 # A4 landscape pages: gantt-1.png, …
librelib render out/BSMS_lab2.pod -o out/gantt.png --scale weeks --date-format "dd.MM.yy HH:mm"
librelib render out/BSMS_lab2.pod -o out/gantt.svg --columns name,duration,start,finish
librelib render out/BSMS_lab2.pod --view network -o out/pert.png --width 950 --box-width 300
librelib render out/BSMS_lab2.pod --view wbs -o out/wbs.png --box-width 240 --width 950
librelib render out/BSMS_lab3.pod -o out/gantt3.png --scale weeks          # resource names after the bars (M4)
librelib render out/BSMS_lab3.pod --view resource-sheet -o out/resources.png
librelib render out/BSMS_lab3.pod --view rbs -o out/rbs.png --width 950
```

`--width` splits wide diagrams into pages (the Gantt table is repeated on each, network pages are cut between
boxes); `--dpi` adds pixels without changing the printed size. Rendered examples are checked by
`RenderEngineTest`, which leaves its images in `build/render-check/`.

`librelib build … --dry-run` checks a spec without writing anything. Problems are reported with their place in
the spec, e.g. `error: tasks[3].duration: bad duration "2x": …`.

Lab 4 (M6): critical path and slack, resource usage, over-allocation and its fixes.

```sh
librelib apply out/BSMS_lab3.pod examples/lab4_changes.yaml -o out/BSMS_lab4.pod
librelib show out/BSMS_lab4.pod --critical                   # early/late dates, free and total slack, critical rows
librelib show out/BSMS_lab4.pod --usage --by week            # Resource Usage: hours per week, "!" where over, peaks
librelib show out/BSMS_lab4.pod --usage --from 2026-11-09 --to 2026-11-27          # the same by day, for two weeks
librelib show out/BSMS_lab4.pod --task-usage --by week -f md -o task-usage.md      # Task Usage for the report
librelib check out/BSMS_lab4.pod                             # warning: Інженер IoT over-allocated, period, peak, tasks

librelib render out/BSMS_lab4.pod --view resource-chart --resource ioteng -o out/chart.png   # the histogram
librelib render out/BSMS_lab4.pod --view resource-chart --by week -o out/charts.png          # every busy resource
librelib render out/BSMS_lab4.pod --view resource-usage --by week -o out/resource-usage.png
librelib render out/BSMS_lab4.pod --view task-usage -o out/task-usage.png --width 950        # by day, A4 pages
librelib render out/BSMS_lab4.pod --view gantt --columns name,duration,free_slack,total_slack,start,finish -o out/slack.png

librelib apply out/BSMS_lab4.pod examples/lab4_fix_engineer_changes.yaml -o out/BSMS_lab4_fix1.pod   # = Lab 3
librelib apply out/BSMS_lab4.pod examples/lab4_fix_delay_changes.yaml -o out/BSMS_lab4_fix2.pod
librelib check out/BSMS_lab4_fix2.pod                        # no over-allocation
librelib show out/BSMS_lab4_fix2.pod --critical              # the price: finish 2026-12-30 instead of 12-21
```

Usage counts work resources only (material resources have no hours per day). A resource is over-allocated on a day
when its assignments add up to more than its max units at some time of that day; weekly tables can hide a short
conflict (the week of 23.11 shows 30 h for 40 h available), so the `Peak` column and the over-allocation list are
computed by day whatever `--by` is. The red part of a chart bar is the work above what the resource can do in that
period (max units × its calendar).

Lab 5 (M7): baseline, progress, a pause, a constraint; the cost and tracking tables and the tracking Gantt.

```sh
librelib apply out/BSMS_lab3.pod examples/lab5_changes.yaml -o out/BSMS_lab5.pod
librelib show out/BSMS_lab5.pod --costs                     # % complete, cost, actual, remaining, baseline, variance, work
librelib show out/BSMS_lab5.pod --costs -f md -o costs.md   # the Lab 5 cost table for the report
librelib show out/BSMS_lab5.pod --tracking                  # actual dates, baseline vs current, variances, constraints
librelib show out/BSMS_lab5.pod --stats                     # Project > Statistics: current, baseline, actual, remaining
librelib render out/BSMS_lab5.pod --view tracking-gantt -o out/tracking.png        # grey baseline bars under the plan
librelib check out/BSMS_lab5.pod                            # also: missed deadlines, progress without a baseline

librelib apply out/BSMS_lab3.pod examples/lab5_pause_changes.yaml -o out/BSMS_lab5_pause.pod   # a real pause (split)
```

The baseline must be saved before the progress is entered: a change set applies its own sections first and its
`steps` afterwards, one by one, so `steps: [{baseline: save}, {tasks: [...]}]` does it in one file. ProjectLibre's
Update Project leaves 0-day milestones at 0 % (in the GUI too); mark them with `percent_complete: 100`. A constraint
date is stored as ProjectLibre's next working instant (a Must Finish On 2026-10-14 17:00 shows as 2026-10-15 08:00,
the same schedule).
