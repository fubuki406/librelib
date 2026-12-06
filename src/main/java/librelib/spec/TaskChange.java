package librelib.spec;

import java.util.ArrayList;
import java.util.List;

/**
 * One entry of a change set's {@code tasks} (docs/architecture.md §7.2). With {@code ref} it changes a task of the
 * file or one created earlier in the change set; without {@code ref} it creates a task. Absent fields stay as they
 * are; the other fields are those of {@link TaskSpec}.
 *
 * <p>Where a task goes: a new task goes to the end of the outline, or to the end of the task whose {@code children}
 * list it is in; {@code insert_before} / {@code insert_after} put it (new or existing) next to another task, as its
 * sibling; {@code parent} makes it the last sub-task of another task. An existing task listed under
 * {@code children} moves to the end of that task unless it is already one of its sub-tasks.
 *
 * @param ref                the task to change: key, exact unique name, or {@code #row} (its row in the file before
 *                           the change set)
 * @param remove             {@code true} deletes the task with its sub-tasks, links and assignments
 * @param parent             move or create the task as the last sub-task of this task
 * @param insertBefore       move or create the task right before this task (same parent)
 * @param insertAfter        move or create the task right after this task (same parent)
 * @param after              replaces all predecessors (together with {@code predecessors}): finish-to-start links
 * @param predecessors       replaces all predecessors: links in full form ({@code req SS+2d})
 * @param addPredecessors    adds links (full form) to the existing ones
 * @param removePredecessors removes the links from these tasks
 * @param assign             replaces the assignments ({@code pm}, {@code "ba 50%"}, {@code "kit 2"})
 * @param addAssign          adds assignments to the existing ones
 * @param removeAssign       removes the assignments of these resources
 * @param constraint         scheduling constraint (M7); {@code {type: asap}} removes one
 * @param deadline           deadline (M7): {@code 2026-10-30}
 * @param percentComplete    progress (M7): {@code 50}, {@code 50%} (0 to 100); a summary task passes it on to its
 *                           sub-tasks, as typing it into the GUI does
 * @param actualStart        actual start (M7, Update Tasks): {@code 2026-10-06T08:00}
 * @param actualFinish       actual finish (M7): the task is then 100% complete
 * @param pause              a pause in an unfinished task (M7): the remaining work moves this much later, starting
 *                           where the work stopped ({@code 1d}); a split, as the GUI's split tool makes it
 * @param resume             the same as {@code pause}, given as the date the remaining work resumes
 * @param children           sub-tasks: new ones (no {@code ref}) or existing ones moved here ({@code ref})
 */
public record TaskChange(
        String ref,
        Boolean remove,
        String parent,
        String insertBefore,
        String insertAfter,
        String key,
        String name,
        String duration,
        Boolean estimated,
        Boolean milestone,
        String wbs,
        String notes,
        List<String> after,
        List<String> predecessors,
        List<String> addPredecessors,
        List<String> removePredecessors,
        List<String> assign,
        List<String> addAssign,
        List<String> removeAssign,
        String type,
        Boolean effortDriven,
        Double fixedCost,
        String fixedCostAccrual,
        ConstraintSpec constraint,
        String deadline,
        String percentComplete,
        String actualStart,
        String actualFinish,
        String pause,
        String resume,
        List<TaskChange> children) {

    public TaskChange {
        // null = not given (keeps the existing list); an empty list clears it
        after = after == null ? null : List.copyOf(after);
        predecessors = predecessors == null ? null : List.copyOf(predecessors);
        addPredecessors = addPredecessors == null ? List.of() : List.copyOf(addPredecessors);
        removePredecessors = removePredecessors == null ? List.of() : List.copyOf(removePredecessors);
        assign = assign == null ? null : List.copyOf(assign);
        addAssign = addAssign == null ? List.of() : List.copyOf(addAssign);
        removeAssign = removeAssign == null ? List.of() : List.copyOf(removeAssign);
        children = children == null ? List.of() : nonNull(children);
    }

    private static List<TaskChange> nonNull(List<TaskChange> list) {
        return java.util.Collections.unmodifiableList(new ArrayList<>(list)); // may hold null entries (reported)
    }

    public boolean isRemove() {
        return Boolean.TRUE.equals(remove);
    }

    /** True if the links are replaced ({@code after} and/or {@code predecessors} given). */
    public boolean replacesLinks() {
        return after != null || predecessors != null;
    }

    /** The task's own fields in spec form (for the shared checks and setters); links and assignments left out. */
    public TaskSpec toSpec() {
        return new TaskSpec(key, name, duration, estimated, milestone, wbs, notes, List.of(), List.of(), List.of(),
                type, effortDriven, fixedCost, fixedCostAccrual, constraint, deadline, List.of());
    }

    /** Names of the fields given that only leaf tasks take. */
    public List<String> leafOnlyFields() {
        List<String> f = new ArrayList<>();
        if (duration != null) f.add("duration");
        if (estimated != null) f.add("estimated");
        if (milestone != null) f.add("milestone");
        if (assign != null && !assign.isEmpty()) f.add("assign");
        if (!addAssign.isEmpty()) f.add("add_assign");
        if (type != null) f.add("type");
        if (effortDriven != null) f.add("effort_driven");
        if (fixedCost != null) f.add("fixed_cost");
        if (fixedCostAccrual != null) f.add("fixed_cost_accrual");
        if (constraint != null) f.add("constraint");
        if (actualStart != null) f.add("actual_start");
        if (actualFinish != null) f.add("actual_finish");
        if (pause != null) f.add("pause");
        if (resume != null) f.add("resume");
        return f;
    }

    /** True if progress is entered (M7): % complete, actual dates, a pause. */
    public boolean hasProgress() {
        return percentComplete != null || actualStart != null || actualFinish != null || pause != null || resume != null;
    }

    /** True if any field other than {@code ref} and {@code remove} is given. */
    public boolean hasFields() {
        return parent != null || insertBefore != null || insertAfter != null || key != null || name != null
                || duration != null || estimated != null || milestone != null || wbs != null || notes != null
                || after != null || predecessors != null || !addPredecessors.isEmpty()
                || !removePredecessors.isEmpty() || assign != null || !addAssign.isEmpty() || !removeAssign.isEmpty()
                || type != null || effortDriven != null || fixedCost != null || fixedCostAccrual != null
                || constraint != null || deadline != null || hasProgress() || !children.isEmpty();
    }
}
