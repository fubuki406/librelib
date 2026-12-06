package librelib.testing;

import librelib.report.Json;
import librelib.report.Snapshot;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Runs the librelib CLI in a fresh JVM, the way the installed launcher does: the main runtime class path
 * (without ProjectLibre) and {@code librelib.boot.Main}, which locates ProjectLibre itself.
 *
 * <p>Every engine test that writes a {@code .pod} re-opens it this way (docs/decisions.md D8): some
 * problems, like the GUI's blank outline rows, are invisible when re-reading in the same JVM.
 */
public final class NewJvm {

    /** Set by build.gradle.kts: the main runtime class path. */
    public static final String CLASSPATH_PROPERTY = "librelib.test.classpath";

    private static final List<String> RUNTIME_ARGS = List.of(
            "-Djava.awt.headless=true", "-Duser.timezone=UTC", "-Duser.language=en", "-Duser.country=US",
            "-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8");

    public record Result(int exitCode, String stdout, String stderr) {}

    private NewJvm() {}

    /** Runs {@code librelib <args>}; ProjectLibre is found through env {@code LIBRELIB_PROJECTLIBRE_HOME}. */
    public static Result librelib(String... args) throws IOException, InterruptedException {
        String classpath = System.getProperty(CLASSPATH_PROPERTY);
        if (classpath == null || classpath.isBlank()) {
            throw new IllegalStateException(CLASSPATH_PROPERTY + " is not set (run tests through Gradle)");
        }
        List<String> cmd = new ArrayList<>();
        cmd.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        cmd.addAll(RUNTIME_ARGS);
        cmd.add("-cp");
        cmd.add(classpath);
        cmd.add("librelib.boot.Main");
        cmd.addAll(List.of(args));

        Path out = Files.createTempFile("librelib-out", ".txt");
        Path err = Files.createTempFile("librelib-err", ".txt");
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd).redirectOutput(out.toFile()).redirectError(err.toFile());
            Path jar = ProjectLibreAvailable.jar();
            if (jar != null) {
                pb.environment().put("LIBRELIB_PROJECTLIBRE_HOME", jar.toString());
            }
            Process p = pb.start();
            if (!p.waitFor(120, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                throw new IllegalStateException("librelib timed out: " + cmd);
            }
            return new Result(p.exitValue(), Files.readString(out, StandardCharsets.UTF_8),
                    stripJvmNotices(Files.readString(err, StandardCharsets.UTF_8)));
        } finally {
            Files.deleteIfExists(out);
            Files.deleteIfExists(err);
        }
    }

    /** The JVM announces JAVA_TOOL_OPTIONS of the environment on stderr; that is not librelib output. */
    private static String stripJvmNotices(String stderr) {
        return stderr.lines().filter(l -> !l.startsWith("Picked up ")).map(l -> l + "\n")
                .collect(java.util.stream.Collectors.joining());
    }

    /** Re-opens a {@code .pod} in a fresh JVM and returns its full snapshot ({@code show --format json}). */
    public static Snapshot reopen(Path pod) throws IOException, InterruptedException {
        Result r = librelib("show", pod.toAbsolutePath().toString(), "--format", "json");
        if (r.exitCode() != 0) {
            throw new AssertionError("librelib show failed (" + r.exitCode() + "): " + r.stderr() + r.stdout());
        }
        return Json.readSnapshot(r.stdout());
    }
}
