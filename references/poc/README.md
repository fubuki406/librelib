# librelib — proof of concept

Creates a ProjectLibre project for **Lab 1 (BSMS)** from a YAML description, saves it
as a native `.pod`, re-opens it and prints the schedule ProjectLibre computed.
No GUI is involved.

![BSMS_lab1.pod opened in ProjectLibre](out/BSMS_lab1_in_projectlibre.png)

## Requirements

- ProjectLibre 1.9.x installed (default `C:\Program Files\ProjectLibre`; otherwise set
  `LIBRELIB_PROJECTLIBRE_HOME`). Its jar and its bundled JVM are used. No separate Java is needed.
- `uv`.

## Run

```powershell
cd references/poc
uv run poc.py build lab1_bsms.yaml -o out/BSMS_lab1.pod   # create the project
uv run poc.py show out/BSMS_lab1.pod                       # inspect any .pod
uv run poc.py show ../BSMS_план_робіт_уточнено.pod --json  # e.g. the course work file
```

`--verbose` shows ProjectLibre's own console output, which is hidden by default.

## What it demonstrates

| Lab 1 requirement | In `lab1_bsms.yaml` |
|---|---|
| project name, manager, start date | `project:` |
| 8 h/day, 40 h/week, 20 days/month | `calendar:` |
| short working day 13.10 (08–12, 13–16) and holiday 14.10 | `calendar.exceptions` |
| task list with durations, phases (summary tasks) | `tasks:` with `children` |
| ≥ 4 milestones (0 days) | `duration: 0d` |
| finish-to-start links | `after: [key]` (full form `predecessors: ["key SS+2d"]` is also supported) |

The output was checked three ways:
1. It is re-read in a fresh process through ProjectLibre's binary reader.
2. The calendar is honoured: "Вибір сенсорів" (4.75 d) runs 13.10 08:00 → 20.10 16:00, skipping the
   holiday and using the 7-hour short day.
3. It was opened in the real ProjectLibre GUI (screenshot above).

## Files

- `librelib_poc/engine.py`: JVM bootstrap plus open, new and save through ProjectLibre's own classes.
- `librelib_poc/builder.py`: YAML spec → ProjectLibre model (calendar, tasks, outline, links).
- `librelib_poc/inspect.py`: computed schedule (dates, slack, critical path) as a table or JSON.
- `poc.py`: the command-line interface.

## Diagram spike

`uv run render_spike.py out/BSMS_lab1.pod` renders ProjectLibre's own offline Gantt and network
renderers to `out/spike_gantt.png` and `out/spike_pert.png`. The network diagram is complete. In the Gantt
image the bars and timescale are correct but the table cells are still empty (to be fixed in M3).

This is throw-away code. The real implementation is in Java and follows `docs/plan.md`.
