# librelib

Create, edit, inspect and draw **ProjectLibre** `.pod` project files **without the GUI**, from YAML.

librelib is a command-line tool (Java 21) that drives ProjectLibre's own engine headlessly. The files it writes open
in the ProjectLibre GUI exactly as if they had been made there, and what it reads back (dates, critical path, slack,
costs, over-allocation, progress) is what the GUI shows. It is built for AI agents and their humans working through
the project-management labs: a plan is a short YAML file, each next lab is a change set, and every report diagram is
one command.

```sh
librelib build examples/lab1.yaml -o out/lab1.pod                     # a plan from a spec
librelib apply out/lab1.pod examples/lab2_changes.yaml -o out/lab2.pod # the next lab: phases and links
librelib check out/lab2.pod                                           # lab rules: milestones, links
librelib show out/lab2.pod --tasks -f md                              # computed dates as a Markdown table
librelib render out/lab2.pod -o out/gantt.png --width 950             # the Gantt chart for the report
```

## What it covers

| Lab | librelib |
|---|---|
| 1. Project, calendars, tasks, milestones | `build` from a spec: project information, calendar options, week days and exceptions, named calendars, estimated durations, milestones |
| 2. Links and phases | FS/SS/FF/SF with lags and leads, nested phases; `check` for the milestone rules |
| 3. Resources | work and material resources with every resource-sheet field, assignments with units or quantities, task types |
| 4. Analysis | critical path, free/total slack, Resource and Task Usage, over-allocation periods; histogram and usage diagrams |
| 5. Tracking | baseline, Update Project, % complete, actual dates, pauses (splits), the 8 constraint types; cost and tracking tables, Tracking Gantt |
| 6. Statistics | `show --stats` |

Diagrams (`render`): Gantt, Tracking Gantt, network (PERT), WBS, RBS, resource sheet, resource histogram, Resource and
Task Usage, as PNG or SVG, split into report pages on request. Files made in the GUI can be edited too (`apply` with
refs by name or row) or turned into a spec (`dump`).

## Requirements

- **Java 21** (e.g. Eclipse Temurin). The build uses the Gradle wrapper; no Gradle install needed.
- **ProjectLibre 1.9.x** installed (Windows installer or the official Linux `.deb`). librelib loads its jar at runtime
  and never ships it.
- Windows or Linux.

## Install

```sh
./gradlew installDist                         # Windows: gradlew.bat installDist
build/install/librelib/bin/librelib doctor    # Windows: build\install\librelib\bin\librelib.bat doctor
```

`doctor` checks Java, finds ProjectLibre (or use `LIBRELIB_PROJECTLIBRE_HOME` / `--projectlibre PATH`), checks fonts and
runs a build → save → re-open smoke test. Put `build/install/librelib/bin` on `PATH` to call it as `librelib`.

## Commands

| Command | Purpose |
|---|---|
| `build SPEC -o OUT.pod` | a new file from a YAML/JSON spec |
| `apply FILE.pod CHANGES -o OUT.pod` | change a file: tasks, resources, links, assignments, calendars, baseline, progress |
| `show FILE.pod` | computed values as table, Markdown, JSON or CSV |
| `check FILE.pod` | lab rules and warnings (unlinked tasks, negative slack, over-allocation, missed deadlines) |
| `render FILE.pod --view VIEW -o OUT.png` | report diagrams |
| `dump FILE.pod` | a spec of any file's inputs |
| `schema [--changes]` | JSON Schema of specs and change sets |
| `doctor` | environment check |

Every command takes `--dry-run` or `--help` where it makes sense. Exit codes: 0 ok, 1 findings in the spec or the
lab rules, 2 engine, file or usage errors.

## Documentation

- [docs/usage.md](docs/usage.md): the usage guide (setup, lab-by-lab workflow, spec and change-set reference, diagrams,
  errors, ProjectLibre behaviours worth knowing).
- [examples/](examples/README.md): runnable specs and change sets for Labs 1–5.
- [docs/INDEX.md](docs/INDEX.md): all project documents: architecture, decisions, plan, research.
- AI agents: [CLAUDE.md](CLAUDE.md) and the skill in [.claude/skills/librelib](.claude/skills/librelib/SKILL.md).

## Development

```sh
./gradlew test                  # unit + engine tests (engine tests need ProjectLibre; -PskipEngine skips them)
./gradlew test -PupdateSnapshots  # after an intended output change; review the golden-file diff
```

Engine tests re-open every written file in a fresh JVM. Before closing a milestone the whole suite also runs in a Linux
container with the official `.deb`, including an automated check that opens every example in the real ProjectLibre GUI
and compares it cell by cell with `librelib show` ([docker/linux-test](docker/linux-test/README.md)). Working rules:
[docs/working-rules.md](docs/working-rules.md).

`vendor/projectlibre-src` (not in git) is an optional read-only clone of ProjectLibre's source for reference:
`git clone https://git.code.sf.net/p/projectlibre/code vendor/projectlibre-src`.

## License note

ProjectLibre is licensed under the CPAL; librelib compiles against the user's installed copy and does not redistribute
it.
