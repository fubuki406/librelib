package librelib.cli;

import librelib.engine.Dumper;
import librelib.engine.EngineException;
import librelib.engine.PodSession;
import librelib.spec.SpecWriter;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

/** {@code librelib dump FILE.pod [-o SPEC.yaml]}: an editable spec (inputs only) from any .pod. */
@Command(name = "dump", mixinStandardHelpOptions = true,
        description = {"Write a spec (YAML) from any .pod: the inputs only (tasks, durations, links, resources,"
                + " assignments, calendars), so that 'librelib build' makes the same plan again.",
                "What a spec does not carry (progress, the baseline, task calendars) is listed as comments at the top"
                        + " and on stderr."})
final class DumpCommand implements Callable<Integer> {

    @Parameters(paramLabel = "FILE.pod", description = "The file to read.")
    Path file;

    @Option(names = {"-o", "--output"}, paramLabel = "SPEC.yaml", description = "Write here (UTF-8) instead of stdout.")
    Path output;

    @Option(names = "--add-keys", description = "Give every task and resource without a key one (t<row>, r<row>)."
            + " Without it, refs use the exact name, or #row when names repeat.")
    boolean addKeys;

    @Spec
    CommandSpec spec;

    @Override
    public Integer call() {
        if (CliSupport.engineMissing(spec)) {
            return ExitCodes.ENGINE;
        }
        try {
            PodSession session = PodSession.open(file);
            Dumper.Dump dump = Dumper.dump(session, addKeys);
            List<String> header = new ArrayList<>();
            header.add("Spec dumped by librelib from " + file.getFileName() + " (inputs only; build it with");
            header.add("'librelib build SPEC -o OUT.pod'; docs/architecture.md §7).");
            if (!dump.notes().isEmpty()) {
                header.add("");
                header.add("Not carried over:");
                for (String n : dump.notes()) {
                    header.add("- " + n);
                }
            }
            CliSupport.write(spec, output, SpecWriter.write(dump.spec(), header));
            for (String n : dump.notes()) {
                spec.commandLine().getErr().println("note: " + n);
            }
            if (output != null) {
                spec.commandLine().getOut().println("Wrote " + output.toAbsolutePath().normalize() + ": "
                        + countTasks(dump.spec().tasks()) + " tasks, " + dump.spec().resources().size() + " resources");
            }
            return ExitCodes.OK;
        } catch (EngineException e) {
            spec.commandLine().getErr().println("librelib: " + e.getMessage());
            return ExitCodes.ENGINE;
        } catch (IOException e) {
            spec.commandLine().getErr().println("librelib: cannot write " + output + ": " + e);
            return ExitCodes.ENGINE;
        }
    }

    private static int countTasks(List<librelib.spec.TaskSpec> tasks) {
        int n = 0;
        for (librelib.spec.TaskSpec t : tasks) {
            n += 1 + countTasks(t.children());
        }
        return n;
    }
}
