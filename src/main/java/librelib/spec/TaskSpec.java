package librelib.spec;

import java.util.List;

/**
 * A task. A task with {@code children} is a summary task (its dates come from its children).
 *
 * @param key              stable identifier used by links and later change sets; stored in the task's Text30 field
 * @param name             task name (required)
 * @param duration         {@code 2d}, {@code 4.75d}, {@code 16h}, {@code 1w}, {@code 0d} (milestone), {@code 5d?}
 *                         (estimated). Leaf tasks without a duration get ProjectLibre's default ({@code 1 day?}).
 * @param estimated        marks the duration as estimated (same as a trailing {@code ?})
 * @param milestone        {@code true} without a duration makes a 0-day milestone; with a non-zero duration it sets
 *                         "Mark task as milestone"
 * @param wbs              WBS code (ProjectLibre's WBS column is free text)
 * @param notes            task notes
 * @param after            predecessors linked finish-to-start without lag: refs (key, exact name or {@code #row})
 * @param predecessors     predecessors in full form: {@code req SS+2d}, {@code params FS-1d}, {@code spec FF},
 *                         {@code b SS+50%} (a share of the predecessor's duration)
 * @param assign           resource assignments (M4): {@code pm}, {@code "ba 50%"} (work units), {@code "kit 2"}
 *                         (material quantity). As in the Assign Resources dialog, assigning keeps the duration.
 * @param type             task type: {@code fixed_units} (ProjectLibre's default), {@code fixed_duration},
 *                         {@code fixed_work}
 * @param effortDriven     effort driven (ProjectLibre's default: true)
 * @param fixedCost        a fixed cost of the task, on top of its resources' costs
 * @param fixedCostAccrual when the fixed cost is incurred: {@code start}, {@code end} (ProjectLibre's default),
 *                         {@code prorated}
 * @param constraint       scheduling constraint (M7): {@code {type: must_start_on, date: 2026-10-23T08:00}};
 *                         default {@code asap}
 * @param deadline         a deadline (M7): {@code 2026-10-30}; ProjectLibre keeps it at the end of that day
 * @param children         sub-tasks
 */
public record TaskSpec(
        String key,
        String name,
        String duration,
        Boolean estimated,
        Boolean milestone,
        String wbs,
        String notes,
        List<String> after,
        List<String> predecessors,
        List<String> assign,
        String type,
        Boolean effortDriven,
        Double fixedCost,
        String fixedCostAccrual,
        ConstraintSpec constraint,
        String deadline,
        List<TaskSpec> children) {

    public TaskSpec {
        after = after == null ? List.of() : List.copyOf(after);
        predecessors = predecessors == null ? List.of() : List.copyOf(predecessors);
        assign = assign == null ? List.of() : List.copyOf(assign);
        children = children == null ? List.of() : List.copyOf(children);
    }

    @com.fasterxml.jackson.annotation.JsonIgnore
    public boolean isSummary() {
        return !children.isEmpty();
    }
}
