# Lab requirements → ProjectLibre features

Source: assignments `references/labs/ЛБ_*.pdf`, reports `references/labs/ЛР* *.docx`,
course work `references/Курсова робота Управління IT-проєктами.pdf` and its file
`references/BSMS_план_робіт_уточнено.pod`. The labs are **incremental**: each one opens the
previous lab's `.pod` and extends it. Editing existing files is therefore as important as creating them.

Scope rule (user, 2026-12-06): cover **everything the labs use plus tightly related features**.
Priority: **P1** = in scope (labs and closely related), **P2** = in scope if cheap, decide during the milestone.
Milestones refer to `../plan.md`.

## Model features

| Lab | Requirement | ProjectLibre feature | Pri | M |
|---|---|---|---|---|
| 1 | project name, manager, notes, start date, forward scheduling | Project information | P1 | M1 |
| 1 | 8 h/day, 40 h/week, 20 days/month | calendar options | P1 | M1 |
| 1 | short working days, extra non-working days | base calendar exceptions | P1 | M1 |
| 1 | custom working week (e.g. Saturday 08–12), new calendar assigned to project | week days, named base calendars | P1 | M1 |
| 1 | tasks with durations, estimated (`5d?`) | task name, duration, estimated | P1 | M1 |
| 1 | ≥ 4 milestones | 0-duration tasks | P1 | M1 |
| 1 | adjust start/finish of tasks via table/Gantt | manual start → constraint (SNET) | P1 | M7 (constraints) |
| 1 | delete / insert tasks | outline edits | P1 | M5 |
| 2 | links FS/SS/FF/SF, lag / lead | predecessors | P1 | M2 |
| 2 | phases | summary tasks (indent/outdent) | P1 | M2 |
| 2 | every milestone linked | lint check | P1 | M2 |
| 3 | work resources & material resources | resource type | P1 | M4 |
| 3 | initials, group, max units, std rate, overtime rate, cost per use, accrue at, base calendar, material label | resource fields | P1 | M4 |
| 3 | assign resources (units %, material quantity) | assignments | P1 | M4 |
| 3/4 | change units without changing duration (fixed duration) | task type, effort-driven | P1 | M4 |
| CW | resource-specific calendars (night shift, 24 h) | resource base calendar | P1 | M4 |
| 4 | predecessors/successors overview | read | P1 | M6 |
| 4 | work per assignment / per resource / per period | read: timephased data | P1 | M6 |
| 4 | over-allocation detection and its periods | analysis | P1 | M6 |
| 4 | critical path; Free / Total Slack; negative slack | read: computed fields | P1 | M6 |
| 5 | save baseline (all / selected tasks), clear baseline | snapshot 0 | P1 | M7 |
| 5 | milestone done, % complete per task, actual start | progress fields | P1 | M7 |
| 5 | "Update work as complete through <date>" for selected tasks | Update Project | P1 | M7 |
| 5 | pause: part done, remainder moved later | stop / resume (split) | P1 | M7 |
| 5 | Cost, Actual Cost, Remaining Cost, Baseline Cost, Work, % Complete | read: computed fields | P1 | M7 |
| 5 | constraints ASAP → Must Start On / Finish No Later Than (all 8 types) | constraint type + date | P1 | M7 |
| 6 | statistics: start, finish, duration, work, actual / remaining work, cost | read: project fields | P1 | M1/M7 |
| CW | WBS codes | read: WBS | P1 | M1 |
| — | deadlines | task deadline | P2 | M7 |
| — | fixed cost per task | fixed cost + accrual | P2 | M4 |

## Diagrams for reports (in scope, user decision 2026-12-06)

| View in labs | Labs | librelib `render --view` | How | M |
|---|---|---|---|---|
| Gantt chart (table + bars, critical in red) | 1–5 | `gantt` | ProjectLibre offline renderer | M3 |
| Network (PERT) diagram | 2, 4 | `network` | ProjectLibre offline renderer | M3 |
| WBS chart | CW | `wbs` | ProjectLibre offline renderer | M3 |
| Resource sheet | 3 | `resource-sheet` | ProjectLibre offline renderer (resource cache) | M4 |
| Charts / histogram of a resource | 4 | `resource-chart` | own Java2D from usage series | M6 |
| Task Usage / Resource Usage | 4 | `task-usage`, `resource-usage` | own Java2D table (+ md/csv via `show`) | M6 |
| Tracking Gantt with baseline bars | 5 | `tracking-gantt` | ProjectLibre offline renderer | M7 |
| Cost table | 5 | `show --costs --format md` (+ optional table image) | report renderer | M7 |
| Project statistics | 6 | `show --stats` | report renderer | M1 |

## Out of scope
Subprojects/portfolios, server/enterprise features, custom field formulas, filters/groups/view
configuration, automatic levelling, recurring tasks, import/export of MPP/MPX/XML/Planner, timesheets,
XML-only operation without ProjectLibre, macOS.
