package librelib.spec;

import java.util.List;

/**
 * A whole plan, as written in a YAML/JSON spec (docs/architecture.md §7). Field names are snake_case in the file.
 * Absent lists are read as empty lists.
 *
 * @param project   project information (required)
 * @param calendar  calendar options and the project calendar
 * @param calendars extra named base calendars
 * @param resources the resource sheet, in row order (M4)
 * @param tasks     tasks in outline order; a task with {@code children} is a summary task
 * @param steps     change sets applied to the built plan, in order (M7: Save Baseline, progress, …; docs/architecture.md
 *                  §7.4)
 */
public record ProjectSpec(
        ProjectInfoSpec project,
        CalendarSpec calendar,
        List<BaseCalendarSpec> calendars,
        List<ResourceSpec> resources,
        List<TaskSpec> tasks,
        List<ChangeSet> steps) {

    public ProjectSpec {
        steps = steps == null ? List.of() : java.util.Collections.unmodifiableList(new java.util.ArrayList<>(steps));
        calendars = calendars == null ? List.of() : List.copyOf(calendars);
        resources = resources == null ? List.of() : List.copyOf(resources);
        tasks = tasks == null ? List.of() : List.copyOf(tasks);
    }
}
