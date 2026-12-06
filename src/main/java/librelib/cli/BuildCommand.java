package librelib.cli;

import librelib.engine.Builder;
import librelib.engine.EngineException;
import librelib.engine.Extractor;
import librelib.engine.PodSession;
import librelib.report.Snapshot;
import librelib.spec.ProjectSpec;
import librelib.spec.SpecException;
import librelib.spec.SpecIO;
import librelib.spec.SpecProblem;
import librelib.spec.SpecValidator;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;
import picocli.CommandLine.Model.CommandSpec;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;

/** {@code librelib build SPEC -o OUT.pod}: a new .pod from a YAML spec. */
@Command(name = "build", mixinStandardHelpOptions = true,
        description = {"Create a new .pod file from a YAML (or JSON) spec.",
                "Problems are reported as '<path>: <message>', e.g. 'tasks[3].duration: bad duration'."})
final class BuildCommand implements Callable<Integer> {

    @Parameters(paramLabel = "SPEC", description = "Spec file (YAML or JSON), see examples/.")
    Path specFile;

    @Option(names = {"-o", "--output"}, paramLabel = "OUT.pod", description = "File to write.")
    Path output;

    @Option(names = "--no-backup", description = "Do not keep an existing OUT.pod as OUT.pod.bak.")
    boolean noBackup;

    @Option(names = "--dry-run", description = "Validate and build in memory, but write nothing.")
    boolean dryRun;

    @Spec
    CommandSpec spec;

    @Override
    public Integer call() {
        if (output == null && !dryRun) {
            spec.commandLine().getErr().println("librelib build: give -o OUT.pod (or --dry-run)");
            return ExitCodes.ENGINE;
        }
        ProjectSpec projectSpec;
        List<SpecProblem> warnings;
        try {
            projectSpec = SpecIO.read(specFile);
            warnings = SpecValidator.require(projectSpec);
        } catch (SpecException e) {
            CliSupport.printProblems(spec, e.problems());
            return ExitCodes.FINDINGS;
        } catch (java.nio.file.NoSuchFileException e) {
            spec.commandLine().getErr().println("librelib: spec file not found: " + specFile);
            return ExitCodes.ENGINE;
        } catch (IOException e) {
            spec.commandLine().getErr().println("librelib: cannot read " + specFile + ": " + e);
            return ExitCodes.ENGINE;
        }
        CliSupport.printProblems(spec, warnings);
        if (CliSupport.engineMissing(spec)) {
            return ExitCodes.ENGINE;
        }
        try {
            List<SpecProblem> stepWarnings = new java.util.ArrayList<>();
            PodSession session = Builder.build(projectSpec, stepWarnings);
            CliSupport.printProblems(spec, stepWarnings);
            Snapshot.ProjectInfo info = Extractor.snapshot(session,
                    Extractor.Sections.NONE.withProject()).project();
            String summary = info.taskCount() + " tasks, " + info.start() + " → " + info.finish();
            if (dryRun) {
                spec.commandLine().getOut().println("OK (dry run, nothing written): " + summary);
            } else {
                Path file = session.save(output, !noBackup);
                spec.commandLine().getOut().println("Wrote " + file + ": " + summary);
            }
            return ExitCodes.OK;
        } catch (SpecException e) {
            CliSupport.printProblems(spec, e.problems());
            return ExitCodes.FINDINGS;
        } catch (EngineException e) {
            spec.commandLine().getErr().println("librelib: " + e.getMessage());
            return ExitCodes.ENGINE;
        }
    }
}
