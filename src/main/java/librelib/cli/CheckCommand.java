package librelib.cli;

import librelib.engine.EngineException;
import librelib.engine.Extractor;
import librelib.engine.PodSession;
import librelib.engine.UsageReader;
import librelib.report.Period;
import librelib.report.Checks;
import librelib.report.Json;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.Callable;

/** {@code librelib check FILE.pod}: the lab lint rules (docs/architecture.md §10). */
@Command(name = "check", mixinStandardHelpOptions = true,
        description = {"Check a .pod file against the lab rules.",
                "Errors: fewer than 4 milestones, a milestone not linked, no linked milestone at the project finish."
                        + " Warnings: tasks without predecessors or successors, negative slack, over-allocated work"
                        + " resources (Lab 4), tasks finishing after their deadline, progress without a baseline (Lab 5), a task marked as a milestone that has a duration, a task left at the top level between two phases.",
                "Exit code 1 if there are errors (with --strict also for warnings)."})
final class CheckCommand implements Callable<Integer> {

    enum Format { table, md, json }

    @Parameters(paramLabel = "FILE.pod", description = "ProjectLibre file to check.")
    Path file;

    @Option(names = {"-f", "--format"}, paramLabel = "FORMAT", defaultValue = "table",
            description = "table (default), md or json.")
    Format format;

    @Option(names = "--strict", description = "Warnings fail the check too (exit code 1).")
    boolean strict;

    @Option(names = {"-o", "--output"}, paramLabel = "FILE", description = "Write to FILE (UTF-8) instead of stdout.")
    Path output;

    @Spec
    CommandSpec spec;

    @Override
    public Integer call() throws IOException {
        if (CliSupport.engineMissing(spec)) {
            return ExitCodes.ENGINE;
        }
        Checks.Report report;
        try {
            PodSession session = PodSession.open(file);
            report = Checks.run(Extractor.snapshot(session, Extractor.Sections.NONE.withProject().withTasks())
                    .withUsage(UsageReader.read(session, new UsageReader.Options(Period.day, null, null, false, true))));
        } catch (EngineException e) {
            spec.commandLine().getErr().println("librelib: " + e.getMessage());
            return ExitCodes.ENGINE;
        }
        String text = switch (format) {
            case json -> Json.write(report) + System.lineSeparator();
            case md -> (report.findings().isEmpty() ? "" : Checks.table(report).markdown() + "\n")
                    + "**Result:** " + Checks.summary(report) + "\n";
            case table -> (report.findings().isEmpty() ? "" : Checks.table(report).text() + "\n")
                    + "Result: " + Checks.summary(report) + "\n";
        };
        CliSupport.write(spec, output, text);
        boolean failed = report.errors() > 0 || (strict && report.warnings() > 0);
        return failed ? ExitCodes.FINDINGS : ExitCodes.OK;
    }
}
