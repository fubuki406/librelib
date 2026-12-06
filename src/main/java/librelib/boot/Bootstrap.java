package librelib.boot;

import java.io.PrintStream;
import java.util.Optional;

/**
 * State established by {@link Main} before the CLI is loaded: where ProjectLibre was found and the real
 * console streams (System.out/err may be redirected to keep ProjectLibre's own chatter out of the output).
 *
 * <p>Loaded by the application class loader and shared with the CLI in the child loader.
 */
public final class Bootstrap {

    private static volatile ProjectLibreLocator.Result location =
            new ProjectLibreLocator.Result(Optional.empty(), java.util.List.of());
    private static volatile ConsoleStreams console;

    private Bootstrap() {}

    static void init(ProjectLibreLocator.Result loc, ConsoleStreams streams) {
        location = loc;
        console = streams;
    }

    /** How ProjectLibre was located (or every place that was tried). */
    public static ProjectLibreLocator.Result location() {
        return location;
    }

    public static Optional<ProjectLibreLocator.Found> projectLibre() {
        return location.found();
    }

    /** Console streams for user-facing output; falls back to System.out/err when not started via {@link Main}. */
    public static ConsoleStreams console() {
        ConsoleStreams c = console;
        return c != null ? c : ConsoleStreams.passThrough();
    }

    public static PrintStream out() {
        return console().out();
    }

    public static PrintStream err() {
        return console().err();
    }
}
