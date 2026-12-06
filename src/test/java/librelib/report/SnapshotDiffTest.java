package librelib.report;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class SnapshotDiffTest {

    private static Snapshot.TaskRow task(int id, String name, String start, String resources) {
        return new Snapshot.TaskRow(id, null, String.valueOf(id), null, 0, name, false, false, false, "1 day", start,
                start, null, null, null, "fixed_units", true, "8 hours", 0, null, null, resources,
                false, "0 days", "0 days", null, null, null, null);
    }

    private static Snapshot of(List<Snapshot.TaskRow> tasks) {
        return new Snapshot(null, null, tasks, null, null, null, null);
    }

    @Test
    void ignoresResourceOrder() {
        Snapshot a = of(List.of(task(1, "A", "2026-10-05 08:00", "x;y"), task(2, "B", "2026-10-06 08:00", null)));
        Snapshot b = of(List.of(task(1, "A", "2026-10-05 08:00", "y;x"), task(2, "B", "2026-10-06 08:00", null)));
        assertThat(SnapshotDiff.compare(a, b, Set.of())).isEmpty();
    }

    @Test
    void reportsChangedFieldsAndMissingTasks() {
        Snapshot a = of(List.of(task(1, "A", "2026-10-05 08:00", null), task(2, "Only A", "2026-10-06 08:00", null)));
        Snapshot b = of(List.of(task(1, "A", "2026-10-07 08:00", null)));
        List<SnapshotDiff.Difference> d = SnapshotDiff.compare(a, b, Set.of());
        assertThat(d).extracting(SnapshotDiff.Difference::item, SnapshotDiff.Difference::field)
                .contains(org.assertj.core.groups.Tuple.tuple("A", "start"), org.assertj.core.groups.Tuple.tuple("Only A", "(item)"));
        assertThat(SnapshotDiff.compare(a, b, Set.of("start", "finish", "(item)"))).extracting(SnapshotDiff.Difference::field)
                .doesNotContain("start");
    }
}
