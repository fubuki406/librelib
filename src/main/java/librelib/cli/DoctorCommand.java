package librelib.cli;

import librelib.boot.Bootstrap;
import librelib.boot.ProjectLibreLocator;
import librelib.boot.RuntimeSetup;
import librelib.engine.EngineInfo;
import picocli.CommandLine.Command;
import picocli.CommandLine.Spec;
import picocli.CommandLine.Model.CommandSpec;

import java.awt.Font;
import java.io.PrintWriter;
import java.util.List;
import java.util.concurrent.Callable;

/** {@code librelib doctor}: checks the JDK, ProjectLibre, runtime settings and fonts, then runs a smoke test. */
@Command(name = "doctor", mixinStandardHelpOptions = true,
        description = "Check the environment: JDK, ProjectLibre installation and version, runtime settings,"
                + " fonts, and a build/save/re-open smoke test.")
final class DoctorCommand implements Callable<Integer> {

    static final String CYRILLIC_SAMPLE = "Графік робіт ЇїІіЄєҐґ";

    @Spec
    CommandSpec spec;

    private PrintWriter out;
    private int failures;

    @Override
    public Integer call() {
        out = spec.commandLine().getOut();
        out.println("librelib doctor");

        int feature = Runtime.version().feature();
        check(feature >= 21, false, "Java", System.getProperty("java.version") + " ("
                + System.getProperty("java.vendor") + "), " + System.getProperty("java.home")
                + (feature >= 21 ? "" : "  -- JDK 21 or newer is required"));
        out.printf("  [INFO] %-13s %s %s (%s)%n", "OS", System.getProperty("os.name"),
                System.getProperty("os.version"), System.getProperty("os.arch"));

        List<String> problems = RuntimeSetup.problems();
        check(problems.isEmpty(), false, "Runtime",
                problems.isEmpty() ? "headless, time zone UTC, locale en_US" : String.join("; ", problems));

        ProjectLibreLocator.Result loc = Bootstrap.location();
        if (loc.found().isEmpty()) {
            check(false, false, "ProjectLibre", "not found. Install ProjectLibre 1.9.x, set "
                    + ProjectLibreLocator.ENV_HOME + " or pass --projectlibre. Tried:");
            loc.tried().forEach(t -> out.println("                       " + t));
        } else {
            ProjectLibreLocator.Found f = loc.found().get();
            check(true, false, "ProjectLibre", f.jar() + " (" + f.source() + ")");
            checkEngine();
        }
        checkFonts();

        out.println(failures == 0 ? "Result: OK" : "Result: " + failures + " problem(s) found");
        return failures == 0 ? ExitCodes.OK : ExitCodes.ENGINE;
    }

    /** Only called when the ProjectLibre jar is on the class path: EngineInfo links against it. */
    private void checkEngine() {
        String version;
        try {
            version = EngineInfo.projectLibreVersion();
        } catch (LinkageError | RuntimeException e) {
            check(false, false, "Version", "cannot load ProjectLibre classes: " + e);
            return;
        }
        boolean supported = version != null && version.startsWith(EngineInfo.SUPPORTED_SERIES);
        check(supported, true, "Version", (version == null ? "unknown" : version)
                + (supported ? "" : "  -- librelib is tested with " + EngineInfo.SUPPORTED_SERIES + "x"));

        EngineInfo.SmokeResult smoke = EngineInfo.smokeTest();
        check(smoke.ok(), false, "Smoke test", smoke.detail());
        if (!smoke.ok()) {
            String log = Bootstrap.console().capturedLog().strip();
            if (!log.isEmpty()) {
                out.println("  ProjectLibre output (tail):");
                log.lines().skip(Math.max(0, log.lines().count() - 20)).forEach(l -> out.println("    " + l));
            }
        }
    }

    /** Diagrams (M3+) need a font with Cyrillic glyphs; on Linux install e.g. fonts-dejavu. */
    private void checkFonts() {
        try {
            Font font = new Font(Font.SANS_SERIF, Font.PLAIN, 12);
            int missing = font.canDisplayUpTo(CYRILLIC_SAMPLE);
            check(missing == -1, true, "Fonts", missing == -1
                    ? "SansSerif renders Cyrillic (" + font.getFontName() + ")"
                    : "SansSerif has no Cyrillic glyphs; install a Cyrillic font (Linux: fonts-dejavu)");
        } catch (Throwable e) {
            check(false, true, "Fonts", "font system unavailable: " + e
                    + " (Linux: install fontconfig and fonts-dejavu)");
        }
    }

    /** Prints one check line. A failed {@code warnOnly} check is shown as WARN and does not fail doctor. */
    private void check(boolean ok, boolean warnOnly, String what, String detail) {
        String tag = ok ? " OK " : warnOnly ? "WARN" : "FAIL";
        if (!ok && !warnOnly) {
            failures++;
        }
        out.printf("  [%s] %-13s %s%n", tag, what, detail);
    }
}
