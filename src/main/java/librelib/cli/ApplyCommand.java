package librelib.cli;

import librelib.engine.Applier;
import librelib.engine.EngineException;
import librelib.engine.Extractor;
import librelib.engine.PodSession;
import librelib.report.Snapshot;
import librelib.spec.ChangeSet;
import librelib.spec.SpecException;
import librelib.spec.SpecIO;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.Callable;

/** {@code librelib apply FILE.pod CHANGES.yaml [-o OUT.pod]}: edit an existing file with a change set. */
@Command(name = "apply", mixinStandardHelpOptions = true,
        description = {"Change an existing .pod file with a change set (YAML or JSON): add, change, move and remove"
                + " tasks, resources, assignments, links and calendar entries.",
                "Without -o the file is changed in place and the old version is kept as FILE.pod.bak.",
                "Problems are reported as '<path>: <message>', e.g. 'tasks[2].ref: unknown task \"x\"'."})
final class ApplyCommand implements Callable<Integer> {

    @Parameters(index = "0", paramLabel = "FILE.pod", description = "The file to change.")
    Path file;

    @Parameters(index = "1", paramLabel = "CHANGES", description = "Change set (YAML or JSON), see examples/.")
    Path changesFile;

    @Option(names = {"-o", "--output"}, paramLabel = "OUT.pod",
            description = "Write the result here instead of changing FILE.pod.")
    Path output;

    @Option(names = "--no-backup", description = "Do not keep the file being replaced as <name>.pod.bak.")
    boolean noBackup;

    @Option(names = "--dry-run", description = "Validate and apply in memory, but write nothing.")
    boolean dryRun;

    @Spec
    CommandSpec spec;

    @Override
    public Integer call() {
        ChangeSet changes;
        try {
            changes = SpecIO.readChanges(changesFile);
        } catch (SpecException e) {
            CliSupport.printProblems(spec, e.problems());
            return ExitCodes.FINDINGS;
        } catch (java.nio.file.NoSuchFileException e) {
            spec.commandLine().getErr().println("librelib: change set not found: " + changesFile);
            return ExitCodes.ENGINE;
        } catch (IOException e) {
            spec.commandLine().getErr().println("librelib: cannot read " + changesFile + ": " + e);
            return ExitCodes.ENGINE;
        }
        if (CliSupport.engineMissing(spec)) {
            return ExitCodes.ENGINE;
        }
        try {
            PodSession session = PodSession.open(file);
            Applier.Result result = Applier.apply(session, changes);
            CliSupport.printProblems(spec, result.warnings());
            Snapshot.ProjectInfo info = Extractor.snapshot(session, Extractor.Sections.NONE.withProject()).project();
            String summary = info.taskCount() + " tasks, " + info.start() + " → " + info.finish()
                    + " (" + result.summary() + ")";
            if (dryRun) {
                spec.commandLine().getOut().println("OK (dry run, nothing written): " + summary);
            } else {
                Path written = session.save(output != null ? output : file, !noBackup);
                spec.commandLine().getOut().println("Wrote " + written + ": " + summary);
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
