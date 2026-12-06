"""Read a project through ProjectLibre's engine and report computed values."""

from __future__ import annotations

from . import engine


def _text(field_name: str, obj) -> str:
    try:
        value = engine.field(field_name).getText(obj, None)
    except KeyError:
        return ""
    return "" if value is None else str(value)


def _depth(task) -> int:
    depth, parent = 0, task.getWbsParentTask()
    while parent is not None:
        depth, parent = depth + 1, parent.getWbsParentTask()
    return depth


def _fmt(ms) -> str:
    return engine.from_millis(ms).strftime("%Y-%m-%d %H:%M")


def summarize(project) -> dict:
    tasks = []
    for t in engine.iter_tasks(project):
        tasks.append(
            {
                "id": int(t.getId()),
                "wbs": _text("wbs", t),
                "name": str(t.getName()),
                "level": _depth(t),
                "summary": bool(t.isWbsParent()),
                "milestone": bool(t.isMilestone()),
                "duration": _text("duration", t),
                "start": _fmt(t.getStart()),
                "finish": _fmt(t.getEnd()),
                "predecessors": _text("predecessors", t),
                "total_slack": _text("totalSlack", t),
                "critical": bool(t.isCritical()),
                "percent_complete": round(float(t.getPercentComplete()) * 100, 1),
                "resources": _text("resourceNames", t),
            }
        )
    cal = project.getWorkCalendar()
    exceptions = []
    for day in cal.getExceptionDays() or []:
        hours = [
            f"{int(r.getStart()) // 3600000:02d}:{int(r.getStart()) // 60000 % 60:02d}-"
            f"{int(r.getEnd()) // 3600000:02d}:{int(r.getEnd()) // 60000 % 60:02d}"
            for r in day.getWorkingHours().getIntervals()
            if r is not None
        ]
        when = engine.from_millis(day.getStart())
        # Exception days are keyed at 00:00 GMT. Off-midnight entries are artifacts of
        # ProjectLibre's own timezone-shifted XML import; show their time to make them visible.
        label = when.date().isoformat() if when.time() == when.min.time() else when.strftime("%Y-%m-%d %H:%M(?)")
        exceptions.append({"date": label, "hours": hours})
    return {
        "project": {
            "name": str(project.getName()),
            "manager": _text("manager", project),
            "start": _fmt(project.getStart()),
            "finish": _fmt(project.getEnd()),
            "duration": _text("duration", project),
            "work": _text("work", project),
            "cost": _text("cost", project),
            "calendar": str(cal.getName()),
            "calendar_exceptions": exceptions,
        },
        "tasks": tasks,
    }


def print_report(data: dict) -> None:
    p = data["project"]
    print(f"Project : {p['name']}   (manager: {p['manager'] or '-'})")
    print(f"Schedule: {p['start']} -> {p['finish']}   duration {p['duration']}, work {p['work']}, cost {p['cost']}")
    exc = ", ".join(f"{e['date']} {'/'.join(e['hours']) or 'non-working'}" for e in p["calendar_exceptions"])
    print(f"Calendar: {p['calendar']}; exceptions: {exc or 'none'}")
    print()
    header = f"{'ID':>3}  {'Task':<52} {'Duration':>11}  {'Start':<16}  {'Finish':<16}  {'Pred':<10} {'Slack':>8}  C"
    print(header)
    print("-" * len(header))
    for t in data["tasks"]:
        mark = "◆ " if t["milestone"] else ("▼ " if t["summary"] else "")
        name = ("  " * t["level"] + mark + t["name"])[:52]
        print(
            f"{t['id']:>3}  {name:<52} {t['duration']:>11}  {t['start']:<16}  {t['finish']:<16}  "
            f"{t['predecessors'][:10]:<10} {t['total_slack']:>8}  {'*' if t['critical'] else ''}"
        )
    print("\n◆ milestone   ▼ summary task   * critical path")
