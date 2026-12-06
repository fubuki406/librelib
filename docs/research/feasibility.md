# Feasibility study: creating ProjectLibre projects without the GUI

Date: 2026-12-06. ProjectLibre version studied: **1.9.8** (installed at `C:\Program Files\ProjectLibre`;
source cloned to `vendor/projectlibre-src`, commit `0530be2`, 2025-04-30).

**Verdict: feasible.** All lab features can be produced as native `.pod` files that open in the
ProjectLibre GUI. A working prototype is in `references/poc`.

## 1. What a `.pod` file is

`LocalFileImporter.exportFile()` (`projectlibre_core/.../exchange/LocalFileImporter.java`) writes:

```
[Java ObjectOutputStream]  "1.0.0"  +  com.projectlibre1.server.data.ProjectData
"@@@@@@@@@@ProjectLibreSeparator_MSXML@@@@@@@@@@"
[MS Project XML (MSPDI)]   written by ProjectLibre's MSPDISerializer (MPXJ)
```

- The binary part nests another layer: every task, resource and calendar is a `SerializedDataObject`
  whose `byte[] serialized` holds Java serialization of ProjectLibre's internal domain classes
  (`NormalTask`, `EnterpriseResource`, `WorkingCalendar`, ...). Several of these use custom `writeObject`.
- On load, ProjectLibre reads the **binary part**. Only if that fails does it fall back to the XML part
  ("Trying to recover with XML..."). A file that *starts* with `<?xml` is opened as MS Project XML directly.

## 2. Options evaluated

| Option | Verdict | Why |
|---|---|---|
| A. Write the Java object stream from Python | ✗ rejected | We would have to reimplement serialization of ProjectLibre's whole internal object graph (custom `writeObject`, class descriptors, serialVersionUIDs). Very fragile. |
| B. Write MS Project XML only (pure Python), let ProjectLibre "recover" it | ✗ not sufficient | The XML importer (`MspImporter` + `Mpx*Converter`) **drops** resource type (material resources become work resources) and task % complete. Lab 3 and Lab 5 need both. Unit quirks too: `CostPerUse` is read ÷100, and lag is in tenths of minutes. |
| C. Read the embedded XML part for inspection (pure Python) | ⚠ fallback only | ProjectLibre's exporter shifts times by the machine timezone: Kyiv files show `DefaultStartTime 11:00` for 08:00 and duplicate calendar exceptions on the previous day. Cost fields are not exported. Not reliable as the source of truth. |
| **D. Drive ProjectLibre's own Java model in-process (JPype)** | ✅ **chosen** | ProjectLibre itself serializes, schedules and computes everything, so the output is native and the computed values (dates, slack, critical path, costs) are exactly what the GUI shows. |

## 3. Option D: verified facts

All of the following were verified in scripts and then in the POC:

- **JVM**: ProjectLibre ships a jlinked Java 21 runtime without `java.exe`, but it does include
  `runtime/bin/server/jvm.dll`. JPype (`jpype1` 1.8.1) starts it in-process with
  `projectlibre-1.9.8.jar` on the classpath. Startup plus load takes about 1.2 s.
- **Headless works** with `-Djava.awt.headless=true` for: creating a project, tasks, outline, links,
  resources, assignments, calendar exceptions, % complete and material type; saving a native `.pod`;
  loading a `.pod` (binary path).
- **Real-file read**: the course work file `references/BSMS_план_робіт_уточнено.pod` loads.
  Dates, durations, predecessors (`9SS+2 days`, `14FF`, `4FS-1 day`), total/free slack, critical flags,
  % complete, cost, baseline cost, work and resource names all match the GUI.
- **GUI acceptance**: a file built headlessly opens in the ProjectLibre GUI with identical dates
  (`references/poc/out/BSMS_lab1_in_projectlibre.png`).
- **Field API = GUI semantics**: `FieldDictionary.getFieldFromId("Field.xxx").setText(obj, text, null)`
  is the path the spreadsheet uses. It parses `"4.75d"`, `"3SS+2d"`, `"550/h"`, `"50%"` and resource lists,
  so we do not have to re-implement ProjectLibre's input parsing.

## 4. Gotchas found (each one cost a debugging round)

| Symptom | Cause | Fix |
|---|---|---|
| Saved file fails to re-open (NPE in `deserializeResourceAndAddToPool`) | Resources are only serialized when `project.isMaster()` | `project.setMaster(true); setLocal(true)` before saving |
| Calendar exceptions ignored or shifted; times off by +3 h | ProjectLibre treats all times as GMT millis, and the JVM default timezone leaks in | start the JVM with `-Duser.timezone=UTC`; exception days at 00:00 GMT |
| Text parsing/formatting differs by OS locale (`дней`, `₽/час`) | default locale was ru_RU | `-Duser.language=en -Duser.country=US` |
| `"550"` standard rate gave astronomically high costs | a rate without a unit is read as per millisecond | always pass units: `"550/h"` |
| Project start ignored, tasks start "today" | `Project.setStart` alone doesn't constrain scheduling | `setStartConstraint(ms)` + `setStart(ms)` |
| Calendar change not reflected in the schedule | must go through `CalendarService` | `setDayWorkingHours` / `setDayNonWorking` + `saveAndUpdate(cal)` |
| **GUI showed only the first 6 rows** (same-JVM reload looked fine) | the outline keeps 50 blank "void" rows at the end. API-appended tasks land after them, and each parent change adds 50 more | `hierarchy.setNbEndVoidNodes(0)` for new projects; `cleanVoidChildren()` before save. Always verify in a **fresh process**. |
| `ProjectFactory.createProject` / XML recovery path crash headless | they schedule jobs on a GUI job queue | build `Project.createProject(pool, undo)` directly; read via `LocalFileImporter.importFile()` |
| Stray calendar exceptions at 18:00/20:00 in the course file | the file went through ProjectLibre's own (timezone-shifted) XML import at some point (calendar name `…[Imported]`) | treat off-midnight exception days as artifacts; report them |
| *(M1)* Hours per day reset to 8 after re-opening a 7 h/day file | `Project.createWorkspace` stores the `CalendarOption` only when `Environment.isClientSide()` | set the flag only around `exportFile()` (D24) |
| *(M1)* A second project in the same JVM inherited Saturday work time | the built-in "Standard" calendar and the calendar registry are JVM-wide singletons | each project gets its own copy of its built-in calendar (D25) |
| *(M1)* `-1d` kept the previous duration; `1y` became 365 days; `2ed` displayed as 6 days | ProjectLibre's duration parser accepts or ignores odd input silently | validate durations in librelib first (D26) |
| *(M1)* `CalendarOption.toString()` throws `ExceptionInInitializerError` | bundled commons-lang 2 cannot parse Java 21's version string | never call `toString()` on ProjectLibre option objects |
| *(M1)* A task ending exactly at 12:00 shows finish 13:00 | ProjectLibre reports an end on an interval boundary as the next working moment | expected: the GUI shows the same (confirmed by the user and by `GuiMatchTest`) |
| *(M2)* The course work's dates ignore its project-calendar exceptions (13.10 short, 14.10 and 30.10 off) | a task with assigned resources is scheduled on its **resources' calendars**. In the course work those are derived from the base calendar "Пятидневка", which has no exceptions; only the project calendar "Пятидневка[Imported]" has them | expected ProjectLibre behaviour; matters for M4: a resource calendar must carry the holidays itself (or be based on a calendar that has them) |
| *(M2)* The GUI marks a freshly opened file as modified (`*` in the title) when it has links | ProjectLibre recalculates on open; the course work file the GUI saved itself shows the same | harmless; not caused by librelib (seen in `GuiMatchTest` titles) |
| *(M2)* One course work baseline row (row 10) needs 30.10 off, while row 9's baseline and the current schedule work on 30.10 | that baseline row was saved under another calendar state (per-task baselines, Lab 5) | the M2 acceptance test compares 22 rows exactly and explains row 10 (`BuilderEngineTest.lab2ReproducesCourseWorkSchedule`) |
| *(M4)* After a re-open in the GUI, resources lost the project calendar's exceptions (Standard with edits) | reading a `.pod`, ProjectLibre re-links each resource's base calendar **by name** (`CalendarService.findBaseCalendar`); the project calendar itself is read as its own object. Where a built-in of that name already exists in the JVM (always in the GUI), resources get the unedited built-in | resources default to the project calendar; the validator warns about an edited built-in project calendar used by resources; Lab 3 uses a named calendar (D40). The GUI check compares each resource's calendar exceptions |
| *(M4)* A bare rate `550` became 550 per millisecond | ProjectLibre reads a rate without a time unit in its base unit | librelib writes `550/h` for a bare number (D39) |
| *(M4)* `kit 2` with cost per use 240 000 cost 480 000 | ProjectLibre charges a material's cost per use once per unit | expected ProjectLibre behaviour; documented (architecture.md §7.1) |
| *(M4)* Adding a second person to a task halved its duration | an effort-driven fixed-units task keeps its work when a resource is added later; only the Assign Resources dialog's first assignment keeps the duration | add all of a task's resources at once with the dialog's rule (D39) |
| *(M5)* Moving a task into a phase deleted its links | `NodeModel.move` is a cut and paste; the cut calls `Project.remove` → `cleanUp`, which deletes the task's dependencies | re-parent the node and fire "nodes changed", like Indent/Outdent (D44) |
| *(M5)* A deleted resource stayed assigned; a deleted task still counted in its resources' work and cost | `ResourcePool.remove` leaves the assignments; the outline's delete leaves them in the resources' lists until the file is re-opened | remove the assignments first (`AssignmentService.remove`), then the row (D44, D48) |
| *(M5)* A new resource got row 62 in a file with 11 | a file the GUI saved has 50 blank rows in the resource sheet too | remove the blank rows of both outlines when opening for `apply` (D44) |
| *(M5)* Setting an assignment's units did nothing | `Field.assignmentUnits` is read-only (configuration.xml) | the Assign Resources dialog's path: `adjustRemainingUnits` + `forceUnits` (D48) |
| *(M5)* After editing the project calendar, resources kept scheduling on the old days until the file was re-opened | `saveAndUpdate` invalidates only what registered as using the calendar (the project); resource calendars and assignment calendars (task ∩ resource) keep cached days | invalidate them explicitly (D48) |
| *(M5)* The same file opened differently depending on which files the JVM had read before | resource calendars are re-linked by name to the first calendar of that name ever loaded in the JVM (D40) | `PodSession.open` links them to the project calendar of the same name (D48) |
| *(M5)* `dump` of the Lab 1 file failed: no built-in "Standard" | if a file whose calendar is called "Standard" is read first, ProjectLibre registers it under that name and never adds its own | take ProjectLibre's default instance and the fixed ids (D45) |
| *(M5)* The course work shows 5.75 days for a task that the same calendar makes 4.625 days | its project calendar has copies of exceptions shifted to 18:00/20:00 the evening before (XML import); dates use the real exceptions, the duration count used the copies | `dump` leaves the copies out and says so (D47) |
| *(M5)* A material resource's calendar moved dates | the material's assignment is scheduled on its own calendar, like a person's | material resources may name a calendar, and `dump` writes it (D46) |
| *(M7)* The course work's Lab 5 "pause" could not be reproduced with a split (38 h, 219 160.87 instead of 46 h, 265 300) | the course work lengthened the task (4.75 → 5.75 d); a real split keeps the work, and ProjectLibre prorates a material's cost per use by its average units over the span, gap included | reproduce the course work with `duration: 5.75d`; offer `pause`/`resume` as the real split (D56) |
| *(M7)* Update Project left the start milestone at 0 %, and did nothing for a selected phase | it skips tasks whose stop equals their end (0-day milestones); on a summary task it updates nothing | milestones: as in the GUI, set 100 % explicitly; summaries: librelib updates their leaf tasks (D57) |
| *(M7)* Every golden snapshot suddenly had a status date of "last Friday" | `Project.getStatusDate()` answers the end of today when none is set | read the stored field; report it only when Update Project set it (D57) |
| *(M7)* A Must Finish On 2026-10-14 17:00 read back as 2026-10-15 08:00; 13:00 as 12:00 | `setConstraintDate` stores the next working instant (`adjustInsideCalendar`) | expected ProjectLibre behaviour, same schedule; reported and dumped as stored (D57) |
| *(M7)* Summary rows showed cost and actual cost 0 | ProjectLibre's fields read 0 for summary costs; the GUI's table sums them itself | the snapshot's progress/baseline costs and `show --costs` sum the leaf tasks (D57) |

## 5. Constraints and risks

- **Requires a ProjectLibre installation** (jar + bundled JVM). We do not redistribute the jar (CPAL licence).
  Configurable via `LIBRELIB_PROJECTLIBRE_HOME`.
- **Internal, undocumented API.** Pin to 1.9.x and keep all Java calls in one adapter layer (`engine`)
  covered by integration tests.
- One JVM per process (JPype cannot restart it). This is fine for a CLI or library.
- The GUI marks a freshly opened generated file as modified (`*` in the title). This is harmless and to be
  investigated later.
- Per-project "hours per day / week, days per month" live in `CalendarOption`. *Checked in M1:* they persist per
  file only if saved in GUI mode (see the M1 rows in §4 and `decisions.md` D24). The defaults (8/40/20) match the
  labs.

## 6. Addendum (2026-12-06): diagrams, Linux, language

**Diagrams.** ProjectLibre's PDF/print path uses offline renderers in
`projectlibre_ui/.../offline_graphics`: `GanttSVGRenderer` and `NetworkSVGRenderer` (PERT, WBS, RBS).
They paint onto any `Graphics2D`. Spike (`references/poc/render_spike.py`):
- set up with `NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskOutline())` → `renderer.init(project, cache)` → paint into a `BufferedImage`;
- **network (PERT) renders fully** headlessly (`references/poc/out/spike_pert.png`);
- **Gantt** first failed with a null font; after `FontManager.setOfflineDefaultFont(new Font("SansSerif", PLAIN, 11))`
  it renders the timescale, bars, links, milestones and critical colouring, but the **table cells are empty**
  (`spike_gantt.png`). *Solved in M3 (D33):* not the field setup. The cell components get a `null` text colour
  from the cell style, so Swing draws their text in the Graphics' current colour, and the spike had left it white
  after filling the background. Painting with a black Graphics fills every cell; no own table drawing is needed.
  The offline renderers' default `init(project, cache)` uses network zoom -1 (one step smaller than the GUI) and
  the GUI's window of start − 3 days … finish + 30 days; librelib sets both itself (`architecture.md` §9).
- No offline renderer was found for the resource histogram or the usage tables. Those will be drawn from
  extracted data.

**Linux.** ProjectLibre 1.9.8 ships `projectlibre_1.9.8_amd64.deb` / `arm64.deb` (≈ 57 MB),
`projectlibre-1.9.8-2.x86_64.rpm` / `aarch64.rpm` (≈ 76 MB), `projectlibre-1.9.8.tar.gz` and a bare
`projectlibre-1.9.8.jar` (≈ 21–23 MB). The sizes suggest that deb/rpm bundle a runtime (as on Windows) while
tar.gz/jar need a system Java. The install paths are not documented, so they will be verified with the `.deb`
in Docker in M0. *Verified in M0:* the `.deb` bundles a runtime and installs to `/opt/projectlibre`
(jar `lib/app/projectlibre-1.9.8.jar`); see `architecture.md` §5.

**Language.** The work is dominated by calls into ProjectLibre's Java classes. Rendering needs Swing/`Graphics2D`
work and possibly subclassing, which JPype cannot do. Java is therefore the better fit (decision D11).
The JPype findings above apply unchanged to Java, since the same classes and calls are used.

## 7. Prototype

`references/poc`: `uv run poc.py build lab1_bsms.yaml -o out/BSMS_lab1.pod` and `uv run poc.py show <file.pod>`.
See its README.
