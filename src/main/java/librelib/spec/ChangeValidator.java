package librelib.spec;

import librelib.spec.ChangePlan.ResourceItem;
import librelib.spec.ChangePlan.TaskItem;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Checks a change set against the file it is applied to (docs/architecture.md §7.2) and resolves it into a
 * {@link ChangePlan}. The change set is replayed on a model of the file's outline, in order, so that every ref, move
 * and summary-task rule is checked as ProjectLibre will see it. Pure Java: the file is described by a
 * {@link FileIndex}.
 *
 * <p>Refs: a key (Text30, or given to a new task earlier in the change set), an exact unique name, or {@code #row}
 * (the row in the file before the change set).
 */
public final class ChangeValidator {

    /** The problems found and, when there is no error, the plan. */
    public record Result(List<SpecProblem> problems, ChangePlan plan) {
        public boolean hasErrors() {
            return problems.stream().anyMatch(SpecProblem::error);
        }
    }

    private final SpecValidator v = new SpecValidator();
    private final ChangePlan plan = new ChangePlan();
    private final List<TaskItem> tasks = new ArrayList<>();         // every task, file ones first
    private final List<TaskItem> roots = new ArrayList<>();         // top-level tasks in outline order
    private final List<ResourceItem> resources = new ArrayList<>(); // every resource, in sheet order
    private final Map<Object, String> touched = new IdentityHashMap<>();
    private final Map<Object, String> removedBy = new IdentityHashMap<>();
    private final Set<String> calendarNames = new HashSet<>(SpecValidator.BUILTIN_CALENDARS);
    private final List<Entry> entries = new ArrayList<>();
    private final Map<TaskItem, String> movedBy = new IdentityHashMap<>();

    /** A task entry kept for the second pass (fields that depend on the final outline). */
    private record Entry(TaskItem item, TaskChange change, String path) {}

    private ChangeValidator(FileIndex file) {
        for (FileIndex.ResourceInfo r : file.resources()) {
            ResourceItem item = new ResourceItem(r.row(), r.key(), r.name(), r.material(), r.calendar());
            resources.add(item);
            plan.fileResources.add(item);
        }
        Map<Integer, TaskItem> byRow = new HashMap<>();
        for (FileIndex.TaskInfo t : file.tasks()) {
            TaskItem item = new TaskItem(t.row(), t.key(), t.name());
            item.milestone = t.milestone();
            item.percentComplete = t.percentComplete();
            byRow.put(t.row(), item);
            tasks.add(item);
            plan.fileTasks.add(item);
            TaskItem parent = byRow.get(t.parentRow());
            item.parent = parent;
            (parent == null ? roots : parent.children).add(item);
        }
        for (FileIndex.TaskInfo t : file.tasks()) {
            TaskItem item = byRow.get(t.row());
            for (int r : t.assigned()) {
                if (r >= 1 && r <= resources.size()) {
                    item.assigned.add(resources.get(r - 1));
                }
            }
            for (int r : t.predecessors()) {
                TaskItem p = byRow.get(r);
                if (p != null) {
                    item.predecessors.add(p);
                }
            }
        }
        calendarNames.addAll(file.calendars());
    }

    public static Result validate(ChangeSet changes, FileIndex file) {
        ChangeValidator c = new ChangeValidator(file);
        c.check(changes, file);
        List<SpecProblem> problems = List.copyOf(c.v.problems);
        boolean errors = problems.stream().anyMatch(SpecProblem::error);
        return new Result(problems, errors ? null : c.plan);
    }

    private void error(String path, String message) {
        v.error(path, message);
    }

    private void warning(String path, String message) {
        v.warning(path, message);
    }

    private void check(ChangeSet c, FileIndex file) {
        project(c.project());
        calendars(c, file);
        for (int i = 0; i < c.resources().size(); i++) {
            resource(c.resources().get(i), "resources[" + i + "]");
        }
        for (int i = 0; i < c.tasks().size(); i++) {
            task(c.tasks().get(i), "tasks[" + i + "]", null);
        }
        if (!v.problems.stream().anyMatch(SpecProblem::error)) {
            for (Entry e : entries) {
                secondPass(e);
            }
            finalLinks();
        }
        baseline(c.baseline());
        updateProject(c.updateProject());
    }

    // ---------------------------------------------------------------- project and calendars

    private void project(ProjectChange p) {
        if (p == null) {
            return;
        }
        if (p.name() != null && p.name().isBlank()) {
            error("project.name", "must not be empty");
        }
        if (p.start() != null) {
            v.syntax("project.start", () -> Syntax.dateTime(p.start(), Syntax.DEFAULT_START));
        }
    }

    private void calendars(ChangeSet c, FileIndex file) {
        Set<String> inFile = new HashSet<>(file.calendars());
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < c.calendars().size(); i++) {
            BaseCalendarSpec cal = c.calendars().get(i);
            String p = "calendars[" + i + "]";
            if (cal == null) {
                error(p, "empty entry");
                continue;
            }
            if (blank(cal.name())) {
                error(p + ".name", "required");
                continue;
            }
            String name = cal.name().strip();
            if (SpecValidator.BUILTIN_CALENDARS.contains(name)) {
                error(p + ".name", "\"" + name + "\" is a built-in calendar name; choose another name (to edit the"
                        + " project's own copy of it, use calendar.week / calendar.exceptions)");
                continue;
            }
            if (!seen.add(name)) {
                error(p + ".name", "calendar \"" + name + "\" is listed twice; put its changes in one entry");
                continue;
            }
            if (inFile.contains(name)) {
                if (cal.copyOf() != null) {
                    error(p + ".copy_of", "the file already has a calendar \"" + name + "\"; drop copy_of to edit it,"
                            + " or choose another name for a new calendar");
                }
            } else if (cal.copyOf() != null && !calendarNames.contains(cal.copyOf().strip())) {
                error(p + ".copy_of", "unknown calendar \"" + cal.copyOf() + "\" (the file's: "
                        + String.join(", ", file.calendars()) + "; built-in: "
                        + String.join(", ", SpecValidator.BUILTIN_CALENDARS) + "; or one listed earlier)");
            }
            v.checkWeek(p + ".week", cal.week());
            v.checkExceptions(p + ".exceptions", cal.exceptions(), true);
            calendarNames.add(name);
        }
        CalendarSpec cal = c.calendar();
        if (cal == null) {
            return;
        }
        if (cal.name() != null && !calendarNames.contains(cal.name().strip())) {
            error("calendar.name", "unknown calendar \"" + cal.name() + "\" (the file's: "
                    + String.join(", ", file.calendars()) + "; built-in: "
                    + String.join(", ", SpecValidator.BUILTIN_CALENDARS) + "; or define it under calendars)");
        }
        v.positive("calendar.hours_per_day", cal.hoursPerDay(), 24);
        v.positive("calendar.hours_per_week", cal.hoursPerWeek(), 168);
        v.positive("calendar.days_per_month", cal.daysPerMonth(), 31);
        v.checkWeek("calendar.week", cal.week());
        v.checkExceptions("calendar.exceptions", cal.exceptions(), true);
        String projectCalendar = cal.name() != null ? cal.name().strip() : file.projectCalendar();
        boolean edits = !cal.week().isEmpty() || !cal.exceptions().isEmpty();
        if (edits && SpecValidator.BUILTIN_CALENDARS.contains(projectCalendar)
                && file.resources().stream().anyMatch(r -> projectCalendar.equals(r.calendar()))) {
            warning("calendar", "the project calendar is the built-in \"" + projectCalendar + "\" and resources use"
                    + " it: when ProjectLibre opens the file it links them to its own unedited \"" + projectCalendar
                    + "\", so their work would ignore these edits (D40). Give the calendar a name instead");
        }
    }

    // ---------------------------------------------------------------- resources

    private void resource(ResourceChange c, String path) {
        if (c == null) {
            error(path, "empty entry");
            return;
        }
        if (c.ref() != null) {
            Resolved<ResourceItem> r = resolveResource(c.ref());
            if (r.item == null) {
                error(path + ".ref", r.error);
                return;
            }
            ResourceItem item = r.item;
            if (!touch(item, path)) {
                return;
            }
            if (c.isRemove()) {
                if (c.hasFields()) {
                    error(path, "remove: true deletes the resource; give no other fields with it");
                }
                item.removed = true;
                removedBy.put(item, path);
                plan.resourceOps.add(new ChangePlan.RemoveResource(item, path));
                return;
            }
            if (c.name() != null && c.name().isBlank()) {
                error(path + ".name", "must not be empty");
            }
            resourceKey(c.key(), item, path);
            boolean material = c.type() != null ? c.toSpec().isMaterial() : item.material;
            v.checkResourceFields(path, c.toSpec(), material, calendarNames);
            if (c.name() != null) {
                item.name = c.name().strip();
            }
            if (c.key() != null) {
                item.key = c.key();
            }
            item.material = material;
            plan.resourceOps.add(new ChangePlan.UpdateResource(item, c, path));
            return;
        }
        if (c.remove() != null) {
            error(path + ".remove", "remove needs ref: the resource to delete");
            return;
        }
        if (blank(c.name())) {
            error(path + ".name", "required for a new resource (to change one, give ref)");
            return;
        }
        ResourceItem item = new ResourceItem(0, null, c.name().strip(), c.toSpec().isMaterial(), c.calendar());
        resourceKey(c.key(), item, path);
        v.checkResourceFields(path, c.toSpec(), item.material, calendarNames);
        for (ResourceItem other : resources) {
            if (!other.removed && other.name.equals(item.name)) {
                warning(path + ".name", "the name \"" + item.name + "\" is also used by resource " + other.label()
                        + "; assign them by key (the GUI's Resource Names column cannot tell them apart)");
                break;
            }
        }
        item.key = c.key();
        resources.add(item);
        touched.put(item, path);
        plan.resourceOps.add(new ChangePlan.CreateResource(item, c, path));
    }

    private void resourceKey(String key, ResourceItem self, String path) {
        if (key == null) {
            return;
        }
        if (!Syntax.isValidKey(key)) {
            error(path + ".key", "keys are one word of letters, digits, _ . - (got \"" + key + "\")");
            return;
        }
        for (ResourceItem r : resources) {
            if (r != self && !r.removed && key.equals(r.key)) {
                error(path + ".key", "key \"" + key + "\" is already used by resource " + labelWithRow(r)
                        + (self.row == 0 ? "; to change that resource, use ref: " + key : ""));
                return;
            }
        }
    }

    // ---------------------------------------------------------------- tasks: structure (first pass)

    private void task(TaskChange c, String path, TaskItem context) {
        if (c == null) {
            error(path, "empty entry");
            return;
        }
        int placements = (c.parent() != null ? 1 : 0) + (c.insertBefore() != null ? 1 : 0)
                + (c.insertAfter() != null ? 1 : 0);
        if (placements > 1) {
            error(path, "give at most one of parent, insert_before, insert_after");
            return;
        }
        if (context != null && c.parent() != null) {
            error(path + ".parent", "a task under children belongs to the enclosing task; use insert_before or"
                    + " insert_after to place it among its sub-tasks");
            return;
        }
        TaskItem item;
        if (c.ref() != null) {
            Resolved<TaskItem> r = resolveTask(c.ref());
            if (r.item == null) {
                error(path + ".ref", r.error);
                return;
            }
            item = r.item;
            if (!touch(item, path)) {
                return;
            }
            if (c.isRemove()) {
                if (c.hasFields()) {
                    error(path, "remove: true deletes the task (with its sub-tasks); give no other fields with it");
                }
                remove(item, path);
                plan.taskOps.add(new ChangePlan.RemoveTask(item, path));
                return;
            }
            if (c.name() != null && c.name().isBlank()) {
                error(path + ".name", "must not be empty");
            }
            taskKey(c.key(), item, path);
            Place place = placement(c, path, context, item);
            if (place == INVALID) {
                return;
            }
            if (place != null) {
                detach(item);
                TaskItem before = before(place, item);
                attach(item, place.parent, before);
                movedBy.put(item, path);
                plan.taskOps.add(new ChangePlan.MoveTask(item, place.parent, before, path));
            }
        } else {
            if (c.remove() != null) {
                error(path + ".remove", "remove needs ref: the task to delete");
                return;
            }
            if (blank(c.name())) {
                error(path + ".name", "required for a new task (to change one, give ref)");
                return;
            }
            item = new TaskItem(0, null, c.name().strip());
            taskKey(c.key(), item, path);
            Place place = placement(c, path, context, item);
            if (place == INVALID) {
                return;
            }
            if (place == null) {
                place = new Place(context, null, false);
            }
            TaskItem before = before(place, item);
            attach(item, place.parent, before);
            tasks.add(item);
            touched.put(item, path);
            plan.taskOps.add(new ChangePlan.CreateTask(item, place.parent, before, c, path));
        }
        if (c.name() != null && !c.name().isBlank()) {
            item.name = c.name().strip();
        }
        if (c.key() != null) {
            item.key = c.key();
        }
        if (c.ref() != null) {
            plan.taskOps.add(new ChangePlan.UpdateTask(item, c, path));
        }
        entries.add(new Entry(item, c, path));
        for (int i = 0; i < c.children().size(); i++) {
            task(c.children().get(i), path + ".children[" + i + "]", item);
        }
    }

    /** Where a task goes: under {@code parent} (null = top level), before {@code anchor} or after it, or at the end. */
    private record Place(TaskItem parent, TaskItem anchor, boolean afterAnchor) {}

    /** The sibling to insert before, once {@code self} has been taken out of the outline. */
    private TaskItem before(Place place, TaskItem self) {
        if (place.anchor == null) {
            return null;
        }
        if (!place.afterAnchor) {
            return place.anchor;
        }
        List<TaskItem> siblings = place.parent == null ? roots : place.parent.children;
        int i = siblings.indexOf(place.anchor);
        for (int j = i + 1; j < siblings.size(); j++) {
            if (siblings.get(j) != self && !siblings.get(j).removed) {
                return siblings.get(j);
            }
        }
        return null;
    }

    private static final Place INVALID = new Place(null, null, false);

    /** The placement an entry asks for, null for none (the task stays), or {@link #INVALID} after an error. */
    private Place placement(TaskChange c, String path, TaskItem context, TaskItem self) {
        String field = c.insertBefore() != null ? "insert_before" : c.insertAfter() != null ? "insert_after"
                : c.parent() != null ? "parent" : null;
        if (field == null) {
            if (context != null && (self.row == 0 || self.parent != context)) {
                return new Place(context, null, false);
            }
            return null;
        }
        String ref = c.insertBefore() != null ? c.insertBefore() : c.insertAfter() != null ? c.insertAfter() : c.parent();
        Resolved<TaskItem> r = resolveTask(ref);
        if (r.item == null) {
            error(path + "." + field, r.error);
            return INVALID;
        }
        TaskItem anchor = r.item;
        if (anchor == self || self.isAncestorOf(anchor)) {
            error(path + "." + field, "a task cannot be placed " + (field.equals("parent") ? "under" : "next to")
                    + " itself or one of its own sub-tasks (" + anchor.label() + ")");
            return INVALID;
        }
        if (field.equals("parent")) {
            return new Place(anchor, null, false);
        }
        if (context != null && anchor.parent != context) {
            error(path + "." + field, anchor.label() + " is not a sub-task of " + context.label()
                    + "; under children, place a task among the enclosing task's sub-tasks");
            return INVALID;
        }
        return new Place(anchor.parent, anchor, field.equals("insert_after"));
    }

    private void detach(TaskItem item) {
        (item.parent == null ? roots : item.parent.children).remove(item);
        item.parent = null;
    }

    private void attach(TaskItem item, TaskItem parent, TaskItem before) {
        List<TaskItem> list = parent == null ? roots : parent.children;
        int i = before == null ? list.size() : list.indexOf(before);
        list.add(i < 0 ? list.size() : i, item);
        item.parent = parent;
    }

    private void remove(TaskItem item, String path) {
        item.removed = true;
        removedBy.put(item, path);
        for (TaskItem c : item.children) {
            if (!c.removed) {
                remove(c, path);
            }
        }
    }

    private void taskKey(String key, TaskItem self, String path) {
        if (key == null) {
            return;
        }
        if (!Syntax.isValidKey(key)) {
            error(path + ".key", "keys are one word of letters, digits, _ . - (got \"" + key + "\")");
            return;
        }
        for (TaskItem t : tasks) {
            if (t != self && !t.removed && key.equals(t.key)) {
                error(path + ".key", "key \"" + key + "\" is already used by task " + labelWithRow(t)
                        + (self.row == 0 ? "; to change that task, use ref: " + key : ""));
                return;
            }
        }
    }

    // ---------------------------------------------------------------- tasks: fields, assignments, links

    private void secondPass(Entry e) {
        TaskItem item = e.item;
        TaskChange c = e.change;
        String path = e.path;
        if (item.removed) {
            if (c.hasFields()) {
                warning(path, "this task is removed later by " + removedBy.get(item) + "; these changes are lost");
            }
            return;
        }
        boolean summary = item.hasLiveChildren();
        if (summary) {
            for (String f : c.leafOnlyFields()) {
                error(path + "." + f, item.label() + " is a summary task (it has sub-tasks) and takes its dates, work"
                        + " and cost from them; remove " + f);
            }
            List<ResourceItem> kept = new ArrayList<>(item.assigned);
            kept.removeIf(r -> r.removed);
            if (c.assign() != null && c.assign().isEmpty()) {
                kept.clear();
            }
            kept.removeIf(r -> c.removeAssign().stream().anyMatch(ref -> resolveResource(ref).item == r));
            if (!kept.isEmpty() && item.row > 0 && movedOrNewChildren(item)) {
                warning(path, item.label() + " becomes a summary task but keeps its assignments (" + kept
                        + "); remove them with assign: [] if they belong to the sub-tasks");
            }
        } else {
            if (c.duration() != null) {
                v.syntax(path + ".duration", () -> Syntax.duration(c.duration()));
            }
            v.checkTaskResourceFields(path, c.toSpec());
            v.checkConstraint(path + ".constraint", c.constraint());
        }
        v.checkDeadline(path + ".deadline", c.deadline());
        progress(item, c, path, summary);
        assignments(item, c, path);
        links(item, c, path);
    }

    // ---------------------------------------------------------------- tracking (M7)

    /**
     * Progress on one task: % complete (a milestone is 0% or 100%), actual start and finish (the finish means 100%),
     * and a pause, which needs a task in progress once this entry's % complete is set.
     */
    private void progress(TaskItem item, TaskChange c, String path, boolean summary) {
        if (!c.hasProgress()) {
            return;
        }
        Double pc = null;
        if (c.percentComplete() != null) {
            try {
                pc = Syntax.percentComplete(c.percentComplete());
            } catch (Syntax.SyntaxException e) {
                error(path + ".percent_complete", e.getMessage());
                return;
            }
            if (milestone(item, c) && pc > 0 && pc < 1) {
                error(path + ".percent_complete", labelWithRow(item) + " is a milestone (no duration): it is 0% or 100%"
                        + " complete");
            }
        }
        if (summary) {
            plan.progressOps.add(new ChangePlan.ProgressOp(item, c, path));
            return; // the other progress fields are leaf-only (reported with the other leaf-only fields)
        }
        java.time.LocalDateTime start = null;
        java.time.LocalDateTime finish = null;
        if (c.actualStart() != null) {
            start = v.syntaxValue(path + ".actual_start", () -> Syntax.dateTime(c.actualStart(), Syntax.DEFAULT_START));
        }
        if (c.actualFinish() != null) {
            finish = v.syntaxValue(path + ".actual_finish",
                    () -> Syntax.dateTime(c.actualFinish(), Syntax.DEFAULT_FINISH));
            if (pc != null && pc < 1) {
                error(path + ".actual_finish", "an actual finish makes the task 100% complete; drop percent_complete"
                        + " or set it to 100");
            }
        }
        if (start != null && finish != null && finish.isBefore(start)) {
            error(path + ".actual_finish", "is before actual_start");
        }
        if (c.pause() != null && c.resume() != null) {
            error(path + ".pause", "give pause (how long) or resume (when the work goes on), not both");
        } else if (c.pause() != null || c.resume() != null) {
            String field = c.pause() != null ? "pause" : "resume";
            if (c.pause() != null) {
                Syntax.Duration d = v.syntaxValue(path + ".pause", () -> Syntax.duration(c.pause()));
                if (d != null && (d.isZero() || d.estimated())) {
                    error(path + ".pause", "must be a positive duration without ?, e.g. 1d or 4h");
                }
            } else {
                v.syntaxValue(path + ".resume", () -> Syntax.dateTime(c.resume(), Syntax.DEFAULT_START));
            }
            double after = finish != null ? 1 : pc != null ? pc : item.percentComplete;
            if (milestone(item, c)) {
                error(path + "." + field, labelWithRow(item) + " is a milestone; it cannot be paused");
            } else if (after <= 0 || after >= 1) {
                error(path + "." + field, "a pause splits the remaining work of a task in progress; " + labelWithRow(item)
                        + " would be " + Syntax.number(after * 100) + "% complete. Give percent_complete (between 0"
                        + " and 100) in the same entry");
            }
        }
        plan.progressOps.add(new ChangePlan.ProgressOp(item, c, path));
    }

    /** True if the task has no duration after this entry (as far as the change set and the file tell). */
    private static boolean milestone(TaskItem item, TaskChange c) {
        if (c.duration() != null) {
            try {
                return Syntax.duration(c.duration()).isZero();
            } catch (Syntax.SyntaxException e) {
                return false; // reported with the duration
            }
        }
        return item.row == 0 ? Boolean.TRUE.equals(c.milestone()) : item.milestone;
    }

    /** Save Baseline / Clear Baseline: the action and the tasks. */
    private void baseline(BaselineSpec b) {
        if (b == null) {
            return;
        }
        String action = b.action() == null ? "" : b.action().strip().toLowerCase(java.util.Locale.ROOT);
        if (!action.equals("save") && !action.equals("clear")) {
            error("baseline" + (b.tasks() == null ? "" : ".action"), "expected save or clear (got \""
                    + b.action() + "\")");
            return;
        }
        List<TaskItem> selected = selection(b.tasks(), "baseline.tasks");
        if (selected != null || b.tasks() == null) {
            plan.baseline = new ChangePlan.BaselineOp(action.equals("save"), selected, "baseline");
        }
    }

    /** Update Project: one of the two modes, its date, and the tasks. */
    private void updateProject(UpdateProjectSpec u) {
        if (u == null) {
            return;
        }
        String p = "update_project";
        if ((u.completeThrough() == null) == (u.rescheduleAfter() == null)) {
            error(p, "give one of complete_through (mark the work done through that day) and reschedule_after (move"
                    + " the unfinished work after that day)");
            return;
        }
        boolean reschedule = u.rescheduleAfter() != null;
        boolean prorated = true;
        if (u.progress() != null) {
            String s = u.progress().strip().toLowerCase(java.util.Locale.ROOT).replace('-', '_');
            if (reschedule) {
                error(p + ".progress", "goes with complete_through only");
            } else if (s.equals("all_or_nothing")) {
                prorated = false;
            } else if (!s.equals("prorated")) {
                error(p + ".progress", "expected prorated (0% to 100%, the default) or all_or_nothing (0% or 100% only)");
            }
        }
        String field = reschedule ? "reschedule_after" : "complete_through";
        java.time.LocalDate date = v.syntaxValue(p + "." + field,
                () -> Syntax.date(reschedule ? u.rescheduleAfter() : u.completeThrough()));
        List<TaskItem> selected = selection(u.tasks(), p + ".tasks");
        if (date != null && (selected != null || u.tasks() == null)) {
            plan.updateProject = new ChangePlan.UpdateProjectOp(date, reschedule, prorated, selected, p);
        }
    }

    /** The tasks a baseline or Update Project names; null for the whole project or after an error. */
    private List<TaskItem> selection(List<String> refs, String path) {
        if (refs == null) {
            return null;
        }
        if (refs.isEmpty()) {
            error(path, "empty: leave tasks out for the whole project");
            return null;
        }
        List<TaskItem> result = new ArrayList<>();
        boolean ok = true;
        for (int i = 0; i < refs.size(); i++) {
            Resolved<TaskItem> r = resolveTask(refs.get(i));
            if (r.item == null) {
                error(path + "[" + i + "]", r.error);
                ok = false;
            } else if (result.contains(r.item)) {
                error(path + "[" + i + "]", labelWithRow(r.item) + " is listed twice");
                ok = false;
            } else {
                result.add(r.item);
            }
        }
        return ok ? result : null;
    }

    private boolean movedOrNewChildren(TaskItem item) {
        return item.children.stream().anyMatch(ch -> !ch.removed && (ch.row == 0 || movedBy.containsKey(ch)));
    }

    private void assignments(TaskItem item, TaskChange c, String path) {
        if (c.assign() != null && (!c.addAssign().isEmpty() || !c.removeAssign().isEmpty())) {
            error(path + ".assign", "assign replaces the whole list; do not combine it with add_assign or"
                    + " remove_assign");
            return;
        }
        item.assigned.removeIf(r -> r.removed);
        if (c.assign() != null) {
            List<ChangePlan.Units> units = units(c.assign(), path + ".assign", Set.of());
            if (units != null) {
                plan.assignOps.add(new ChangePlan.AssignOp(item, ChangePlan.Mode.REPLACE, units, List.of(), path));
                item.assigned.clear();
                units.forEach(u -> item.assigned.add(u.resource()));
            }
            return;
        }
        if (!c.removeAssign().isEmpty()) {
            List<ResourceItem> remove = new ArrayList<>();
            for (int i = 0; i < c.removeAssign().size(); i++) {
                String p = path + ".remove_assign[" + i + "]";
                Resolved<ResourceItem> r = resolveResource(c.removeAssign().get(i));
                if (r.item == null) {
                    error(p, r.error);
                } else if (!item.assigned.contains(r.item)) {
                    error(p, "resource " + r.item.label() + " is not assigned to " + item.label());
                } else if (remove.contains(r.item)) {
                    error(p, "resource " + r.item.label() + " is listed twice");
                } else {
                    remove.add(r.item);
                }
            }
            plan.assignOps.add(new ChangePlan.AssignOp(item, ChangePlan.Mode.REMOVE, List.of(), remove, path));
            item.assigned.removeAll(remove);
        }
        if (!c.addAssign().isEmpty()) {
            List<ChangePlan.Units> units = units(c.addAssign(), path + ".add_assign", new HashSet<>(item.assigned));
            if (units != null) {
                plan.assignOps.add(new ChangePlan.AssignOp(item, ChangePlan.Mode.ADD, units, List.of(), path));
                units.forEach(u -> item.assigned.add(u.resource()));
            }
        }
    }

    /** Resolves {@code pm}, {@code "ba 50%"}, {@code "kit 2"}; null after an error. */
    private List<ChangePlan.Units> units(List<String> texts, String path, Set<ResourceItem> alreadyAssigned) {
        List<ChangePlan.Units> result = new ArrayList<>();
        Set<ResourceItem> seen = new HashSet<>();
        boolean ok = true;
        for (int i = 0; i < texts.size(); i++) {
            String text = texts.get(i);
            String p = path + "[" + i + "]";
            if (text == null || text.isBlank()) {
                error(p, "empty assignment");
                ok = false;
                continue;
            }
            Resolved<ResourceItem> whole = resolveResource(text);
            Syntax.Assignment parts;
            ResourceItem r;
            if (whole.item != null) {
                r = whole.item;
                parts = new Syntax.Assignment(text.strip(), null, false);
            } else {
                parts = Syntax.assignmentParts(text);
                Resolved<ResourceItem> byRef = parts.amount() == null ? whole : resolveResource(parts.ref());
                if (byRef.item == null) {
                    error(p, byRef.error);
                    ok = false;
                    continue;
                }
                r = byRef.item;
            }
            if (!seen.add(r)) {
                error(p, "resource " + r.label() + " is assigned twice");
                ok = false;
                continue;
            }
            if (alreadyAssigned.contains(r)) {
                error(p, "resource " + r.label() + " is already assigned; to change its units, restate the list"
                        + " with assign");
                ok = false;
                continue;
            }
            try {
                result.add(new ChangePlan.Units(r, Syntax.assignmentUnits(parts, r.material), p));
            } catch (Syntax.SyntaxException e) {
                error(p, e.getMessage());
                ok = false;
            }
        }
        return ok ? result : null;
    }

    private void links(TaskItem item, TaskChange c, String path) {
        boolean add = !c.addPredecessors().isEmpty();
        boolean remove = !c.removePredecessors().isEmpty();
        if (c.replacesLinks() && (add || remove)) {
            error(path + (c.predecessors() != null ? ".predecessors" : ".after"), "after/predecessors replace all"
                    + " links; do not combine them with add_predecessors or remove_predecessors");
            return;
        }
        // links to removed tasks disappear with them (ProjectLibre removes the dependencies)
        for (TaskItem p : List.copyOf(item.predecessors)) {
            if (p.removed) {
                item.predecessors.remove(p);
            }
        }
        if (c.replacesLinks()) {
            List<String> texts = new ArrayList<>();
            List<String> paths = new ArrayList<>();
            List<Boolean> plain = new ArrayList<>();
            List<String> after = c.after() == null ? List.of() : c.after();
            List<String> preds = c.predecessors() == null ? List.of() : c.predecessors();
            for (int i = 0; i < after.size(); i++) {
                texts.add(after.get(i));
                paths.add(path + ".after[" + i + "]");
                plain.add(true);
            }
            for (int i = 0; i < preds.size(); i++) {
                texts.add(preds.get(i));
                paths.add(path + ".predecessors[" + i + "]");
                plain.add(false);
            }
            List<ChangePlan.Link> links = resolveLinks(item, texts, paths, plain, Set.of());
            if (links != null) {
                plan.linkOps.add(new ChangePlan.LinkOp(item, ChangePlan.Mode.REPLACE, links, List.of(), path));
                item.predecessors.clear();
                links.forEach(l -> item.predecessors.add(l.predecessor()));
                item.linksPath = path;
            }
            return;
        }
        if (remove) {
            List<TaskItem> gone = new ArrayList<>();
            for (int i = 0; i < c.removePredecessors().size(); i++) {
                String p = path + ".remove_predecessors[" + i + "]";
                Resolved<TaskItem> r = resolveTask(c.removePredecessors().get(i) == null ? ""
                        : c.removePredecessors().get(i).strip());
                if (r.item == null) {
                    error(p, r.error);
                } else if (!item.predecessors.contains(r.item)) {
                    error(p, r.item.label() + " is not a predecessor of " + item.label());
                } else if (gone.contains(r.item)) {
                    error(p, r.item.label() + " is listed twice");
                } else {
                    gone.add(r.item);
                }
            }
            plan.linkOps.add(new ChangePlan.LinkOp(item, ChangePlan.Mode.REMOVE, List.of(), gone, path));
            item.predecessors.removeAll(gone);
            item.linksPath = path;
        }
        if (add) {
            List<String> texts = c.addPredecessors();
            List<String> paths = new ArrayList<>();
            List<Boolean> plain = new ArrayList<>();
            for (int i = 0; i < texts.size(); i++) {
                paths.add(path + ".add_predecessors[" + i + "]");
                plain.add(false);
            }
            List<ChangePlan.Link> links = resolveLinks(item, texts, paths, plain, new HashSet<>(item.predecessors));
            if (links != null) {
                plan.linkOps.add(new ChangePlan.LinkOp(item, ChangePlan.Mode.ADD, links, List.of(), path));
                links.forEach(l -> item.predecessors.add(l.predecessor()));
                item.linksPath = path;
            }
        }
    }

    private List<ChangePlan.Link> resolveLinks(TaskItem item, List<String> texts, List<String> paths,
                                               List<Boolean> plain, Set<TaskItem> existing) {
        List<ChangePlan.Link> result = new ArrayList<>();
        Set<TaskItem> seen = new HashSet<>();
        boolean ok = true;
        for (int i = 0; i < texts.size(); i++) {
            String text = texts.get(i) == null ? "" : texts.get(i);
            String p = paths.get(i);
            Syntax.Link link;
            try {
                link = plain.get(i) ? new Syntax.Link(text.strip(), Syntax.LinkType.FS, null) : Syntax.link(text);
            } catch (Syntax.SyntaxException e) {
                error(p, e.getMessage());
                ok = false;
                continue;
            }
            Resolved<TaskItem> r = resolveTask(link.ref());
            if (r.item == null) {
                error(p, r.error);
                ok = false;
                continue;
            }
            TaskItem pred = r.item;
            if (pred == item) {
                error(p, "a task cannot depend on itself");
                ok = false;
            } else if (!seen.add(pred) || existing.contains(pred)) {
                error(p, "duplicate predecessor " + pred.label());
                ok = false;
            } else {
                result.add(new ChangePlan.Link(pred, link, p));
            }
        }
        return ok ? result : null;
    }

    /** ProjectLibre drops links between a summary task and its own sub-tasks: report them instead. */
    private void finalLinks() {
        for (TaskItem t : tasks) {
            if (t.removed) {
                continue;
            }
            for (TaskItem p : t.predecessors) {
                if (p.removed || !(p.isAncestorOf(t) || t.isAncestorOf(p))) {
                    continue;
                }
                String where = t.linksPath != null ? t.linksPath : movedBy.containsKey(t) ? movedBy.get(t)
                        : movedBy.containsKey(p) ? movedBy.get(p) : touched.getOrDefault(t, "tasks");
                error(where, "a summary task and its own sub-task cannot be linked (" + p.label() + " → " + t.label()
                        + "); ProjectLibre would drop the link. Remove it (remove_predecessors) or place the tasks"
                        + " differently");
            }
        }
    }

    // ---------------------------------------------------------------- refs

    private record Resolved<T>(T item, String error) {}

    private boolean touch(Object item, String path) {
        String previous = touched.putIfAbsent(item, path);
        if (previous != null) {
            error(path + ".ref", "already changed by " + previous + "; put all changes of one item in one entry");
            return false;
        }
        return true;
    }

    private Resolved<TaskItem> resolveTask(String ref) {
        if (ref == null || ref.isBlank()) {
            return new Resolved<>(null, "empty ref");
        }
        String r = ref.strip();
        TaskItem removedMatch = null;
        for (TaskItem t : tasks) {
            if (r.equals(t.key)) {
                if (!t.removed) {
                    return new Resolved<>(t, null);
                }
                removedMatch = t;
            }
        }
        if (r.matches("#\\d+")) {
            int row = Integer.parseInt(r.substring(1));
            if (row < 1 || row > plan.fileTasks.size()) {
                return new Resolved<>(null, "no task in row " + row + " (the file has " + plan.fileTasks.size()
                        + " tasks; #row is the row before the change set)");
            }
            TaskItem t = plan.fileTasks.get(row - 1);
            return t.removed ? removed(t) : new Resolved<>(t, null);
        }
        List<TaskItem> named = new ArrayList<>();
        for (TaskItem t : tasks) {
            if (r.equals(t.name)) {
                if (!t.removed) {
                    named.add(t);
                } else if (removedMatch == null) {
                    removedMatch = t;
                }
            }
        }
        if (named.size() == 1) {
            return new Resolved<>(named.get(0), null);
        }
        if (named.size() > 1) {
            return new Resolved<>(null, "\"" + r + "\" matches " + named.size() + " tasks; use a key or #row");
        }
        if (removedMatch != null) {
            return removed(removedMatch);
        }
        return new Resolved<>(null, "unknown task \"" + r + "\" (not a key, an exact name or #row of the file, nor"
                + " a key given to a new task earlier in the change set)");
    }

    private <T> Resolved<T> removed(Object item) {
        return new Resolved<>(null, "task " + item + " is removed by " + removedBy.get(item));
    }

    private Resolved<ResourceItem> resolveResource(String ref) {
        if (ref == null || ref.isBlank()) {
            return new Resolved<>(null, "empty resource ref");
        }
        String r = ref.strip();
        ResourceItem removedMatch = null;
        for (ResourceItem res : resources) {
            if (r.equals(res.key)) {
                if (!res.removed) {
                    return new Resolved<>(res, null);
                }
                removedMatch = res;
            }
        }
        if (r.matches("#\\d+")) {
            int row = Integer.parseInt(r.substring(1));
            if (row < 1 || row > plan.fileResources.size()) {
                return new Resolved<>(null, "no resource in row " + row + " (the file has "
                        + plan.fileResources.size() + " resources; #row is the row before the change set)");
            }
            ResourceItem res = plan.fileResources.get(row - 1);
            return res.removed ? removedResource(res) : new Resolved<>(res, null);
        }
        List<ResourceItem> named = new ArrayList<>();
        for (ResourceItem res : resources) {
            if (r.equals(res.name)) {
                if (!res.removed) {
                    named.add(res);
                } else if (removedMatch == null) {
                    removedMatch = res;
                }
            }
        }
        if (named.size() == 1) {
            return new Resolved<>(named.get(0), null);
        }
        if (named.size() > 1) {
            return new Resolved<>(null, "\"" + r + "\" matches " + named.size() + " resources; use a key or #row");
        }
        if (removedMatch != null) {
            return removedResource(removedMatch);
        }
        return new Resolved<>(null, "unknown resource \"" + r + "\" (not a key, an exact name or #row of the file,"
                + " nor a key given to a new resource earlier in the change set)");
    }

    private Resolved<ResourceItem> removedResource(ResourceItem r) {
        return new Resolved<>(null, "resource " + r.label() + " is removed by " + removedBy.get(r));
    }

    private static String labelWithRow(TaskItem t) {
        return t.row > 0 ? "#" + t.row + " (\"" + t.name + "\")" : "\"" + t.name + "\" (new)";
    }

    private static String labelWithRow(ResourceItem r) {
        return r.row > 0 ? "#" + r.row + " (\"" + r.name + "\")" : "\"" + r.name + "\" (new)";
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

}
