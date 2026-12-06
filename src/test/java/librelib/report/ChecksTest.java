package librelib.report;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class ChecksTest {

    static final String START = "2026-10-05 08:00";
    static final String FINISH = "2026-10-09 17:00";

    private final List<Snapshot.TaskRow> rows = new ArrayList<>();

    private void row(int level, String name, String kind, String start, String finish, String preds, String succs) {
        int id = rows.size() + 1;
        rows.add(new Snapshot.TaskRow(id, null, String.valueOf(id), null, level, name, kind.equals("summary"),
                kind.equals("milestone"), false, kind.equals("milestone") ? "0 days" : "1 day", start, finish,
                preds, succs, null, "fixed_units", true, "0 hours", 0, null, null, null,
                false, "0 days", "0 days", null, null, null, null));
    }

    private Checks.Report check() {
        Snapshot.ProjectInfo p = new Snapshot.ProjectInfo("P", null, null, START, FINISH, "Standard", 8, 40, 20,
                rows.size(), 0);
        return Checks.run(new Snapshot(p, null, rows, null, null, null, null));
    }

    /** start → [phase: a → m1] → b → finish, with a phase-level link standing in for its children. */
    private void linkedPlan() {
        row(0, "Start", "milestone", START, START, null, "2");
        row(0, "Phase", "summary", START, "2026-10-06 17:00", "1", "5");
        row(1, "A", "task", START, "2026-10-05 17:00", null, "4");
        row(1, "M1", "milestone", "2026-10-05 17:00", "2026-10-05 17:00", "3", null);
        row(0, "B", "task", "2026-10-06 08:00", FINISH, "2", "7");
        row(0, "M2", "milestone", "2026-10-06 08:00", "2026-10-06 08:00", "1", null);
        row(0, "Finish", "milestone", FINISH, FINISH, "5", null);
    }

    @Test
    void aLinkedPlanIsClean() {
        linkedPlan();
        Checks.Report r = check();
        // A has no predecessor of its own, but its phase has one; M1 and M2 need no successors.
        assertThat(r.findings()).isEmpty();
        assertThat(Checks.summary(r)).isEqualTo("0 errors, 0 warnings");
    }

    @Test
    void unlinkedMilestonesAndDanglingTasks() {
        row(0, "Start", "milestone", START, START, null, null);
        row(0, "A", "task", START, "2026-10-05 17:00", null, null);
        row(0, "Mid", "milestone", START, START, null, "4");
        row(0, "B", "task", START, FINISH, "3", null);
        Checks.Report r = check();
        assertThat(r.findings()).extracting(Checks.Finding::severity, Checks.Finding::rule, Checks.Finding::taskId)
                .containsExactly(
                        tuple("error", "milestones", null),
                        tuple("error", "milestone-unlinked", 1L),
                        tuple("error", "finish-milestone", null),
                        tuple("warning", "no-predecessor", 2L),
                        tuple("warning", "no-successor", 2L),
                        tuple("warning", "no-successor", 4L));
        assertThat(r.errors()).isEqualTo(3);
        assertThat(r.warnings()).isEqualTo(3);
        assertThat(r.findings().get(0).message()).contains("2 milestones", "at least 4");
        // "Mid" sits at the project start but has a successor: it counts as linked (a start milestone).
        assertThat(r.findings()).noneMatch(f -> Long.valueOf(3).equals(f.taskId()));
    }

    @Test
    void aMilestoneLaterInThePlanNeedsAPredecessor() {
        linkedPlan();
        rows.set(5, new Snapshot.TaskRow(6, null, "6", null, 0, "M2", false, true, false, "0 days",
                "2026-10-06 08:00", "2026-10-06 08:00", null, "7", null, "fixed_units", true, "0 hours", 0, null, null, null,
                false, "0 days", "0 days", null, null, null, null));
        Checks.Report r = check();
        assertThat(r.findings()).singleElement().satisfies(f -> {
            assertThat(f.rule()).isEqualTo("milestone-unlinked");
            assertThat(f.taskId()).isEqualTo(6L);
            assertThat(f.message()).contains("no predecessor");
        });
    }

    @Test
    void theFinalMilestoneMustEndTheProject() {
        linkedPlan();
        rows.set(6, new Snapshot.TaskRow(7, null, "7", null, 0, "Finish", false, true, false, "0 days",
                "2026-10-06 17:00", "2026-10-06 17:00", "3", null, null, "fixed_units", true, "0 hours", 0, null, null, null,
                false, "0 days", "0 days", null, null, null, null));
        assertThat(check().findings()).extracting(Checks.Finding::rule).containsExactly("finish-milestone");
    }

    @Test
    void parentsFollowTheOutlineLevels() {
        row(0, "P", "summary", START, FINISH, null, null);
        row(1, "Q", "summary", START, FINISH, null, null);
        row(2, "a", "task", START, FINISH, null, null);
        row(1, "b", "task", START, FINISH, null, null);
        row(0, "c", "task", START, FINISH, null, null);
        assertThat(Checks.parents(rows)).containsExactly(-1, 0, 1, 0, -1);
    }

    @Test
    void tableAndJson() {
        row(0, "A", "task", START, FINISH, null, null);
        Checks.Report r = check();
        assertThat(Checks.table(r).text()).contains("Severity", "no-predecessor", "A");
        assertThat(Json.write(r)).contains("\"task_id\" : 1", "\"rule\" : \"milestones\"")
                .doesNotContain("\"task_id\" : null");
    }

    @Test
    void milestoneFlagOnATaskWithDurationAndAMilestoneOutsideItsPhase() {
        row(0, "Start", "milestone", START, START, null, "2");
        row(0, "Phase 1", "summary", START, FINISH, "1", null);
        row(1, "A", "task", START, "2026-10-05 17:00", "1", "4");
        row(1, "Done", "milestone", "2026-10-05 17:00", "2026-10-05 17:00", "3", "7");
        row(0, "Loose", "milestone", "2026-10-05 17:00", "2026-10-05 17:00", "4", "6");
        row(0, "Phase 2", "summary", FINISH, FINISH, null, null);
        row(1, "B", "task", "2026-10-06 08:00", FINISH, "5", "8");
        row(1, "Flagged", "task", "2026-10-06 08:00", FINISH, "7", "9");
        row(0, "Finish", "milestone", FINISH, FINISH, "8", null);
        rows.set(7, new Snapshot.TaskRow(8, null, "3.2", null, 1, "Flagged", false, true, false, "4 days",
                "2026-10-06 08:00", FINISH, "7", "9", null, "fixed_units", true, "0 hours", 0, null, null, null,
                false, "0 days", "0 days", null, null, null, null));
        assertThat(check().findings()).extracting(Checks.Finding::rule, Checks.Finding::taskId)
                .contains(tuple("outside-phase", 5L), tuple("milestone-with-duration", 8L));
    }
}
