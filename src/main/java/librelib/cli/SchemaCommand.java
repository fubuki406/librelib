package librelib.cli;

import librelib.spec.SchemaExporter;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.Callable;

/** {@code librelib schema [--changes] [-o FILE]}: the JSON Schema of the spec or of change sets (M8, D62). */
@Command(name = "schema", mixinStandardHelpOptions = true,
        description = {"Print the JSON Schema of a spec (build) or, with --changes, of a change set (apply).",
                "The schema is JSON Schema draft 2020-12. Every field has a description; editors and agents can use"
                + " it to complete and check YAML. librelib checks specs itself too (with path-based messages) and also"
                + " accepts the GUI's names where the schema lists the canonical form (fixed_units, must_start_on).",
                "Does not need ProjectLibre."})
final class SchemaCommand implements Callable<Integer> {

    @Option(names = "--changes", description = "The schema of a change set (apply) instead of a spec (build).")
    boolean changes;

    @Option(names = {"-o", "--output"}, paramLabel = "FILE", description = "Write here (UTF-8) instead of stdout.")
    Path output;

    @Spec
    CommandSpec spec;

    @Override
    public Integer call() {
        SchemaExporter.Kind kind = changes ? SchemaExporter.Kind.CHANGES : SchemaExporter.Kind.SPEC;
        try {
            CliSupport.write(spec, output, SchemaExporter.json(kind));
        } catch (IOException e) {
            spec.commandLine().getErr().println("librelib: cannot write " + output + ": " + e);
            return ExitCodes.ENGINE;
        }
        if (output != null) {
            spec.commandLine().getOut().println("Wrote " + output.toAbsolutePath().normalize() + ": JSON Schema of "
                    + (changes ? "a change set" : "a spec"));
        }
        return ExitCodes.OK;
    }
}
