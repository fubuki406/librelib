"""Build a ProjectLibre project from a declarative YAML spec (POC scope: Lab 1/2)."""

from __future__ import annotations

import datetime as dt
import re
from dataclasses import dataclass, field as dc_field

from . import engine

HOUR_MS = 3600 * 1000
PRED_RE = re.compile(r"^\s*(?P<key>[^\s+-]+?)\s*(?P<type>FS|SS|FF|SF)?\s*(?P<lag>[+-]\s*\d+(?:\.\d+)?\s*[a-z]*)?\s*$", re.I)


class SpecError(ValueError):
    pass


@dataclass
class _Row:
    spec: dict
    task: object
    parent: "_Row | None"
    children: list["_Row"] = dc_field(default_factory=list)


def _parse_dt(value) -> dt.datetime:
    if isinstance(value, dt.datetime):
        return value
    if isinstance(value, dt.date):
        return dt.datetime(value.year, value.month, value.day)
    return dt.datetime.fromisoformat(str(value))


def _parse_date(value) -> dt.date:
    if isinstance(value, dt.date) and not isinstance(value, dt.datetime):
        return value
    return dt.date.fromisoformat(str(value))


def _working_hours(ranges: list[str]):
    from com.projectlibre1.pm.calendar import WorkingHours

    wh = WorkingHours()
    for i, rng in enumerate(ranges):
        start, end = (part.strip() for part in rng.split("-"))
        sh, sm = map(int, start.split(":"))
        eh, em = map(int, end.split(":"))
        wh.setInterval(i, (sh * 60 + sm) * 60 * 1000, (eh * 60 + em) * 60 * 1000)
    return wh


def _apply_calendar(project, spec: dict) -> None:
    from com.projectlibre1.options import CalendarOption
    from com.projectlibre1.pm.calendar import CalendarService

    opt = CalendarOption.getInstance()
    if "hours_per_day" in spec:
        opt.setHoursPerDay(float(spec["hours_per_day"]))
    if "hours_per_week" in spec:
        opt.setHoursPerWeek(float(spec["hours_per_week"]))
    if "days_per_month" in spec:
        opt.setDaysPerMonth(float(spec["days_per_month"]))

    cal = project.getWorkCalendar()
    service = CalendarService.getInstance()
    for exc in spec.get("exceptions", []) or []:
        day = engine.to_millis(_parse_date(exc["date"]))
        if exc.get("working", True) is False or not exc.get("hours"):
            service.setDayNonWorking(cal, day)
        else:
            service.setDayWorkingHours(cal, day, _working_hours(exc["hours"]))
    service.saveAndUpdate(cal)


def _create_tasks(project, specs: list[dict], parent: _Row | None, rows: list[_Row]) -> None:
    f_name, f_duration, f_notes = engine.field("name"), engine.field("duration"), engine.field("notes")
    for spec in specs:
        if "name" not in spec:
            raise SpecError(f"task without name: {spec}")
        task = project.createScriptedTask()
        f_name.setText(task, str(spec["name"]), None)
        if parent is not None:
            project.setLocalParent(task, parent.task)
        row = _Row(spec, task, parent)
        rows.append(row)
        if parent is not None:
            parent.children.append(row)
        if spec.get("children"):
            if "duration" in spec:
                raise SpecError(f"summary task '{spec['name']}' must not have a duration")
            _create_tasks(project, spec["children"], row, rows)
        else:
            f_duration.setText(task, str(spec.get("duration", "1d")), None)
        if spec.get("notes"):
            f_notes.setText(task, str(spec["notes"]), None)


def _link_tasks(rows: list[_Row]) -> None:
    keys: dict[str, _Row] = {}
    for row in rows:
        key = row.spec.get("key")
        if key is not None:
            if str(key) in keys:
                raise SpecError(f"duplicate task key: {key}")
            keys[str(key)] = row

    f_pred = engine.field("predecessors")
    for row in rows:
        items = [str(k) for k in row.spec.get("after", []) or []]
        items += [str(p) for p in row.spec.get("predecessors", []) or []]
        if not items:
            continue
        parts = []
        for item in items:
            m = PRED_RE.match(item)
            if not m or m["key"] not in keys:
                raise SpecError(f"task '{row.spec['name']}': bad predecessor '{item}'")
            pred_id = keys[m["key"]].task.getId()
            link_type = (m["type"] or "FS").upper()
            lag = (m["lag"] or "").replace(" ", "")
            parts.append(f"{pred_id}{'' if link_type == 'FS' and not lag else link_type}{lag}")
        f_pred.setText(row.task, ";".join(parts), None)


def build(spec: dict):
    """Create and schedule a ProjectLibre project from a spec dict."""
    engine.start()
    pspec = spec.get("project") or {}
    if "name" not in pspec or "start" not in pspec:
        raise SpecError("project.name and project.start are required")

    project = engine.new_project(str(pspec["name"]))
    start = engine.to_millis(_parse_dt(pspec["start"]))
    project.setStartConstraint(start)
    project.setStart(start)
    if pspec.get("manager"):
        engine.field("manager").setText(project, str(pspec["manager"]), None)
    if pspec.get("notes"):
        engine.field("notes").setText(project, str(pspec["notes"]), None)

    _apply_calendar(project, spec.get("calendar") or {})

    rows: list[_Row] = []
    _create_tasks(project, spec.get("tasks") or [], None, rows)
    _link_tasks(rows)
    project.recalculate()
    return project
