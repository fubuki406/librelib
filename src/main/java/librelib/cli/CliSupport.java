package librelib.cli;

import librelib.boot.Bootstrap;
import librelib.spec.SpecProblem;
import picocli.CommandLine.Model.CommandSpec;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Helpers shared by the commands. */
final class CliSupport {

    private CliSupport() {}

    /** Prints an error and returns true when ProjectLibre was not found (the command must stop with exit 2). */
    static boolean engineMissing(CommandSpec spec) {
        if (Bootstrap.projectLibre().isEmpty()) {
            spec.commandLine().getErr().println("librelib: ProjectLibre not found; run 'librelib doctor'");
            return true;
        }
        return false;
    }

    static void printProblems(CommandSpec spec, List<SpecProblem> problems) {
        PrintWriter err = spec.commandLine().getErr();
        problems.forEach(err::println);
        err.flush();
    }

    /** Writes UTF-8 text to {@code file}, or to stdout when it is null. */
    static void write(CommandSpec spec, Path file, String text) throws IOException {
        if (file == null) {
            PrintWriter out = spec.commandLine().getOut();
            out.print(text);
            out.flush();
        } else {
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(file, text, StandardCharsets.UTF_8);
        }
    }
}
