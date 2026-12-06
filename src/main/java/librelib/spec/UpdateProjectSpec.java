package librelib.spec;

import java.util.List;

/**
 * Tools &gt; Update Project (M7). Exactly one of {@code complete_through} ("Update work as complete through") and
 * {@code reschedule_after} ("Reschedule uncompleted work to start after") is given.
 *
 * @param completeThrough the day through which the work counts as done (the whole day, as in the dialog):
 *                        {@code 2026-10-12}
 * @param progress        with {@code complete_through}: {@code prorated} (default, "Set 0% - 100% complete") or
 *                        {@code all_or_nothing} ("Set 0% or 100% complete only": only tasks that end by then are
 *                        marked 100%)
 * @param rescheduleAfter the day after which the unfinished work is moved
 * @param tasks           refs of the tasks to update (the dialog's "Selected tasks"; a summary task counts with its
 *                        sub-tasks); absent = the entire project
 */
public record UpdateProjectSpec(String completeThrough, String progress, String rescheduleAfter, List<String> tasks) {

    public UpdateProjectSpec {
        tasks = tasks == null ? null : java.util.Collections.unmodifiableList(new java.util.ArrayList<>(tasks));
    }
}
