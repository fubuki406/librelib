package librelib.spec;

import java.util.List;

/**
 * What a change set is checked against: the tasks, resources and calendars of the file it is applied to, as plain
 * values (built by {@code engine.Applier}, so that {@link ChangeValidator} stays free of ProjectLibre).
 *
 * @param tasks           tasks in outline order
 * @param resources       resources in resource-sheet order
 * @param calendars       names of the file's own base calendars (the project calendar and those its resources use)
 * @param projectCalendar name of the project calendar
 */
public record FileIndex(List<TaskInfo> tasks, List<ResourceInfo> resources, List<String> calendars,
                        String projectCalendar) {

    public FileIndex {
        tasks = List.copyOf(tasks);
        resources = List.copyOf(resources);
        calendars = List.copyOf(calendars);
    }

    /**
     * A task row.
     *
     * @param row          1-based row (the GUI's ID)
     * @param key          its key (Text30) or null
     * @param parentRow    the row of its summary task, 0 at the top level
     * @param assigned     rows of the resources assigned to it
     * @param predecessors rows of its predecessors
     * @param milestone    a zero-duration task (M7: its % complete is 0 or 100)
     * @param percentComplete its % complete as a fraction (M7)
     */
    public record TaskInfo(int row, String key, String name, int parentRow, List<Integer> assigned,
                           List<Integer> predecessors, boolean milestone, double percentComplete) {
        public TaskInfo {
            assigned = List.copyOf(assigned);
            predecessors = List.copyOf(predecessors);
        }
    }

    /**
     * A resource row.
     *
     * @param row      1-based row (the resource sheet's ID)
     * @param calendar name of its base calendar (null for none)
     */
    public record ResourceInfo(int row, String key, String name, boolean material, String calendar) {}
}
