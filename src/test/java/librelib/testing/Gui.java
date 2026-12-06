package librelib.testing;

import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Runs {@link GuiProbe} in its own JVM: the real ProjectLibre GUI (not headless) opens a file. Like a user's
 * machine, the JVM keeps a non-UTC time zone (Europe/Kyiv) and gets a fresh home directory, so ProjectLibre's
 * preferences and recent-file list start empty and nothing on the host is touched.
 *
 * <p>Enabled with {@code ./gradlew test -PguiCheck}; needs a display (the Linux container runs Xvfb). Not on Windows:
 * there Java keeps preferences in the registry, which a temporary home does not isolate.
 */
public final class Gui {

    /** Set by build.gradle.kts with -PguiCheck. */
    public static final String ENABLED_PROPERTY = "librelib.guiCheck";
    /** Set by build.gradle.kts: the test runtime class path (ProjectLibre jar + test classes). */
    public static final String CLASSPATH_PROPERTY = "librelib.test.guiClasspath";
    /** The zone the GUI JVM runs in: not UTC on purpose (ProjectLibre must still show the same wall-clock times). */
    public static final String ZONE = "Europe/Kyiv";

    private Gui() {}

    /** Opens {@code pod} in the GUI; the JSON and a screenshot are kept in {@code build/gui-check/<name>.*}. */
    public static GuiProbe.Result open(Path pod, String name) throws IOException, InterruptedException {
        Path outDir = Path.of("build/gui-check").toAbsolutePath();
        Files.createDirectories(outDir);
        Path json = outDir.resolve(name + ".gui.json");
        Path png = outDir.resolve(name + ".png");
        Files.deleteIfExists(json);
        Path home = Files.createTempDirectory("librelib-gui-home");
        List<String> cmd = new ArrayList<>(List.of(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Duser.language=en", "-Duser.country=US", "-Duser.timezone=" + ZONE,
                "-Duser.home=" + home, "-Dfile.encoding=UTF-8",
                "-cp", System.getProperty(CLASSPATH_PROPERTY),
                GuiProbe.class.getName(), pod.toAbsolutePath().toString(), json.toString(), png.toString()));
        Path log = outDir.resolve(name + ".gui.log");
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        if (!p.waitFor(240, TimeUnit.SECONDS)) {
            p.destroyForcibly();
            throw new AssertionError("ProjectLibre GUI probe timed out; see " + log);
        }
        if (!Files.exists(json)) {
            throw new AssertionError("ProjectLibre GUI probe wrote no result (exit " + p.exitValue() + "); see " + log);
        }
        return JsonMapper.builder().build().readValue(Files.readString(json, StandardCharsets.UTF_8),
                GuiProbe.Result.class);
    }

    private static final List<DateTimeFormatter> GUI_DATES = List.of(
            DateTimeFormatter.ofPattern("M/d/yy h:mm a", Locale.US),
            DateTimeFormatter.ofPattern("M/d/yy H:mm", Locale.US),
            DateTimeFormatter.ofPattern("M/d/yy", Locale.US));

    /** A date as the en_US GUI shows it ({@code 10/6/26 8:00 AM}) → {@code 2026-10-06 08:00}. */
    public static String date(String gui) {
        String s = gui.replace('\u202F', ' ').replace('\u00A0', ' ').replace(",", "").strip();
        for (DateTimeFormatter f : GUI_DATES) {
            try {
                return LocalDateTime.parse(s, f).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
            } catch (DateTimeParseException ignored) {
                // next pattern
            }
        }
        return "unparsed: " + gui;
    }
}
