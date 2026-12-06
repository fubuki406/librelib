package librelib.engine;

import com.projectlibre1.pm.task.Task;
import com.projectlibre1.util.VersionUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/** ProjectLibre version and a save/re-open smoke test, for {@code librelib doctor}. */
public final class EngineInfo {

    /** Versions librelib is built and tested against. */
    public static final String SUPPORTED_SERIES = "1.9.";

    private EngineInfo() {}

    /** ProjectLibre's own version string (from its {@code version.properties}), or null if unknown. */
    public static String projectLibreVersion() {
        return VersionUtils.getVersion();
    }

    /** Result of {@link #smokeTest()}. */
    public record SmokeResult(boolean ok, String detail) {}

    /**
     * Builds a two-task project with a link, saves it to a temporary directory, re-opens it and checks
     * the tasks and the computed finish.
     */
    public static SmokeResult smokeTest() {
        Path dir = null;
        try {
            dir = Files.createTempDirectory("librelib-doctor");
            PodSession s = PodSession.create("librelib smoke test");
            s.setStart(Times.toMillis(LocalDateTime.of(2026, 10, 5, 8, 0))); // a Monday
            Task a = s.addTask("Задача A", null);
            Fields.set(a, "duration", "2d");
            Task b = s.addTask("Задача B", null);
            Fields.set(b, "duration", "1d");
            Fields.set(b, "predecessors", String.valueOf(a.getId()));
            Path file = s.save(dir.resolve("smoke.pod"), false);

            PodSession reopened = PodSession.open(file);
            List<Task> tasks = reopened.tasks();
            if (tasks.size() != 2) {
                return new SmokeResult(false, "expected 2 tasks after re-open, found " + tasks.size());
            }
            if (!"Задача B".equals(tasks.get(1).getName())) {
                return new SmokeResult(false, "task name not preserved: " + tasks.get(1).getName());
            }
            String finish = Times.format(tasks.get(1).getEnd());
            if (!"2026-10-07 17:00".equals(finish)) {
                return new SmokeResult(false, "unexpected schedule: task B finishes " + finish
                        + ", expected 2026-10-07 17:00");
            }
            return new SmokeResult(true, "built, saved, re-opened " + Files.size(file) + " bytes; schedule as expected");
        } catch (Exception | LinkageError e) {
            return new SmokeResult(false, e.toString());
        } finally {
            deleteTree(dir);
        }
    }

    private static void deleteTree(Path dir) {
        if (dir == null) {
            return;
        }
        try (Stream<Path> s = Files.walk(dir)) {
            s.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (Exception ignored) {
            // best effort
        }
    }
}
