---
name: librelib
description: Make, change, inspect and draw ProjectLibre .pod project plans from YAML with the librelib CLI (lab files, change sets for the next lab, Gantt/PERT/WBS/resource/tracking diagrams, cost and usage tables, lab rule checks). Use when asked to create or edit a ProjectLibre plan, a .pod file, or the diagrams and tables of a project-management lab report.
---

# librelib

librelib drives ProjectLibre's own engine headlessly, so its `.pod` files open in the GUI exactly as if made there.
Full guide: `docs/usage.md` (setup, the lab-by-lab workflow, spec reference, errors). Runnable examples: `examples/`.

## Workflow

1. **Environment**: `librelib doctor` must end with `Result: OK` (needs Java 21 and ProjectLibre 1.9.x; build the launcher
   with `./gradlew installDist`, it is `build/install/librelib/bin/librelib[.bat]`). Set `JAVA_HOME` if `java` is not on
   `PATH`.
2. **New plan**: write a YAML spec (start from `examples/lab1.yaml` … `lab3.yaml`; fields: `librelib schema`, or
   `docs/usage.md` §4). Give every task and resource a `key`. Then
   `librelib build plan.yaml --dry-run` → fix every `error: <path>: …` → `librelib build plan.yaml -o out/plan.pod`.
3. **Next lab / any edit**: write a change set (`examples/lab2_changes.yaml` … `lab5_changes.yaml`; `docs/usage.md` §5),
   `librelib apply out/plan.pod changes.yaml --dry-run`, then `… -o out/next.pod`. Refs are keys, exact names or `#row`.
   For a file made in the GUI: `librelib dump file.pod --add-keys -o file.yaml` first to see its refs.
4. **Check and read**: `librelib check FILE.pod` (lab rules: ≥ 4 linked milestones, a milestone at the finish, …);
   `librelib show FILE.pod [--tasks|--resources|--critical|--usage|--costs|--tracking|--stats] [-f md|json]`.
5. **Diagrams**: `librelib render FILE.pod --view gantt|network|wbs|resource-sheet|rbs|resource-chart|resource-usage|task-usage|tracking-gantt -o out/x.png`
   with `--width 950 --dpi 192` for A4-landscape report pages.

## Rules of thumb

- Always `--dry-run` first; problems are reported with their path in the YAML, all at once per check phase.
- Tracking (Lab 5): save the baseline before progress, in one change set with
  `steps: [{baseline: save}, {update_project: {...}, tasks: [...]}]`.
- Read results with `show -f json`, not by parsing tables; use `-o FILE` instead of `>` on Windows (UTF-8).
- Report surprising ProjectLibre results as such (`docs/usage.md` §9): unlinked tasks start at the project start,
  assigning keeps the duration, Update Project leaves 0-day milestones at 0 %, and similar.
