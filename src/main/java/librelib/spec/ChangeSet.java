package librelib.spec;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A change set for {@code librelib apply} (docs/architecture.md §7.2): edits to an existing {@code .pod}, applied in
 * the order a person would use the GUI: project information, calendars, resources, tasks (structure, fields,
 * assignments), links; then (M7) the baseline, Update Project and the tasks' progress; then the {@code steps}, each a
 * change set of its own, in order. Every section is optional.
 *
 * @param project       project information to change
 * @param calendar      calendar options, the project's base calendar (switch by {@code name}) and edits to it
 * @param calendars     named base calendars: an existing name edits that calendar, a new name creates it
 *                      ({@code copy_of} a calendar of the file or a built-in one)
 * @param resources     resource changes, in order
 * @param tasks         task changes, in order
 * @param baseline      save or clear the baseline (M7), after this change set's plan edits and before its progress
 * @param updateProject Update Project (M7), before the progress entered on single tasks
 * @param steps         change sets applied one after another, after this one (M7); a step cannot have steps
 */
public record ChangeSet(
        ProjectChange project,
        CalendarSpec calendar,
        List<BaseCalendarSpec> calendars,
        List<ResourceChange> resources,
        List<TaskChange> tasks,
        BaselineSpec baseline,
        UpdateProjectSpec updateProject,
        List<ChangeSet> steps) {

    public ChangeSet {
        calendars = calendars == null ? List.of() : List.copyOf(calendars);
        resources = resources == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(resources));
        tasks = tasks == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(tasks));
        steps = steps == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(steps));
    }

    /** True if anything besides {@code steps} is given. */
    public boolean hasOwnChanges() {
        return project != null || calendar != null || !calendars.isEmpty() || !resources.isEmpty() || !tasks.isEmpty()
                || baseline != null || updateProject != null;
    }
}
