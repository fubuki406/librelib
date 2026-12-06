package librelib.spec;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Save Baseline / Clear Baseline (M7). {@code baseline: save} saves the current plan of every task as the baseline,
 * {@code baseline: clear} removes it; {@code baseline: {action: save, tasks: [req, Етап 1]}} does it for the listed
 * tasks only (the dialog's "Selected tasks"; a summary task counts with its sub-tasks).
 *
 * @param action {@code save} or {@code clear}
 * @param tasks  refs of the tasks (key, exact name or {@code #row}); absent = the whole project
 */
public record BaselineSpec(String action, List<String> tasks) {

    @JsonCreator(mode = JsonCreator.Mode.PROPERTIES)
    public BaselineSpec(@JsonProperty("action") String action, @JsonProperty("tasks") List<String> tasks) {
        this.action = action;
        this.tasks = tasks == null ? null : java.util.Collections.unmodifiableList(new java.util.ArrayList<>(tasks));
    }

    /** {@code baseline: save} / {@code baseline: clear}. */
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static BaselineSpec of(String action) {
        return new BaselineSpec(action, null);
    }
}
