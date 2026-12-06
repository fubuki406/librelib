package librelib.cli;

import librelib.engine.EngineException;
import librelib.engine.Extractor;
import librelib.engine.PodSession;
import librelib.report.Json;
import librelib.report.Snapshot;
import librelib.report.SnapshotDiff;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;

/** {@code librelib diff A.pod B.pod}: what differs between two files, as ProjectLibre computed it. */
@Command(name = "diff", mixinStandardHelpOptions = true,
        description = {"Compare two .pod files field by field: project information, statistics, calendars, tasks and"
                + " resources (matched by name). Useful to check a file made in the GUI against one built by librelib.",
                "Exit code 1 if they differ, 0 if equal."})
final class DiffCommand implements Callable<Integer> {

    enum Format { table, md, json }

    @Parameters(index = "0", paramLabel = "A.pod", description = "First file (shown as column A).")
    Path left;

    @Parameters(index = "1", paramLabel = "B.pod", description = "Second file (shown as column B).")
    Path right;

    @Option(names = {"-f", "--format"}, paramLabel = "FORMAT", defaultValue = "table", description = "table (default), md or json.")
    Format format;

    @Option(names = "--ignore", split = ",", paramLabel = "FIELD",
            description = "Field names to leave out, e.g. total_slack,free_slack,critical (a dotted path or its last part).")
    List<String> ignore = List.of();

    @Option(names = {"-o", "--output"}, paramLabel = "FILE", description = "Write to FILE (UTF-8) instead of stdout.")
    Path output;

    @Spec
    CommandSpec spec;

    @Override
    public Integer call() throws IOException {
        if (CliSupport.engineMissing(spec)) {
            return ExitCodes.ENGINE;
        }
        List<SnapshotDiff.Difference> diff;
        try {
            Snapshot a = Extractor.snapshot(PodSession.open(left), Extractor.Sections.ALL);
            Snapshot b = Extractor.snapshot(PodSession.open(right), Extractor.Sections.ALL);
            diff = SnapshotDiff.compare(a, b, new HashSet<>(ignore));
        } catch (EngineException e) {
            spec.commandLine().getErr().println("librelib: " + e.getMessage());
            return ExitCodes.ENGINE;
        }
        String text = switch (format) {
            case json -> Json.write(diff) + System.lineSeparator();
            case md -> (diff.isEmpty() ? "" : SnapshotDiff.table(diff, "A", "B").markdown() + "\n")
                    + "**Result:** " + diff.size() + " difference" + (diff.size() == 1 ? "" : "s") + "\n";
            case table -> (diff.isEmpty() ? "" : SnapshotDiff.table(diff, "A", "B").text() + "\n")
                    + "Result: " + diff.size() + " difference" + (diff.size() == 1 ? "" : "s") + "\n";
        };
        CliSupport.write(spec, output, text);
        return diff.isEmpty() ? ExitCodes.OK : ExitCodes.FINDINGS;
    }
}
