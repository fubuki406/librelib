package librelib.cli;

import librelib.boot.Bootstrap;
import librelib.boot.Main;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;

/** Root command. Started by {@link Main} inside the class loader that sees ProjectLibre. */
@Command(
        name = "librelib",
        mixinStandardHelpOptions = true,
        versionProvider = LibrelibCommand.Version.class,
        description = "Create, edit, inspect and draw ProjectLibre .pod files without the GUI.",
        subcommands = {DoctorCommand.class, BuildCommand.class, ApplyCommand.class, DumpCommand.class, ShowCommand.class,
                CheckCommand.class, DiffCommand.class,
                RenderCommand.class, SchemaCommand.class},
        exitCodeListHeading = "%nExit codes:%n",
        exitCodeList = {
                "0:ok",
                "1:validation or lint findings",
                "2:engine, I/O or usage error"})
public final class LibrelibCommand implements Runnable {

    /** Parsed early by {@link Main}; declared here so that it is documented and accepted. */
    @Option(names = Main.OPT_PROJECTLIBRE, paramLabel = "PATH", scope = CommandLine.ScopeType.INHERIT,
            description = "ProjectLibre jar or installation directory (default: env LIBRELIB_PROJECTLIBRE_HOME,"
                    + " then known locations, then the projectlibre launcher on PATH).")
    String projectlibre;

    @Option(names = Main.OPT_VERBOSE, scope = CommandLine.ScopeType.INHERIT,
            description = "Show ProjectLibre's own console output (on stderr).")
    boolean verbose;

    @CommandLine.Spec
    CommandLine.Model.CommandSpec spec;

    @Override
    public void run() {
        spec.commandLine().usage(spec.commandLine().getOut());
    }

    /** Called reflectively by {@link Main}. */
    public static int execute(String[] args) {
        CommandLine cl = new CommandLine(new LibrelibCommand());
        cl.setOut(new PrintWriter(Bootstrap.out(), true, StandardCharsets.UTF_8));
        cl.setErr(new PrintWriter(Bootstrap.err(), true, StandardCharsets.UTF_8));
        cl.setCaseInsensitiveEnumValuesAllowed(true);
        cl.setExitCodeExceptionMapper(t -> ExitCodes.ENGINE);
        cl.setExecutionExceptionHandler((ex, cmd, parseResult) -> {
            cmd.getErr().println("librelib: " + ex.getMessage());
            if (verboseRequested(parseResult)) {
                ex.printStackTrace(cmd.getErr());
            } else {
                cmd.getErr().println("(run with --verbose for details)");
            }
            return ExitCodes.ENGINE;
        });
        int code = cl.execute(args);
        // picocli uses 2 for usage errors, which matches our "error" code.
        return code;
    }

    private static boolean verboseRequested(CommandLine.ParseResult pr) {
        return pr != null && pr.hasMatchedOption(Main.OPT_VERBOSE);
    }

    static final class Version implements CommandLine.IVersionProvider {
        @Override
        public String[] getVersion() {
            String v = LibrelibCommand.class.getPackage().getImplementationVersion();
            return new String[] {"librelib " + (v == null ? "dev" : v)};
        }
    }
}
