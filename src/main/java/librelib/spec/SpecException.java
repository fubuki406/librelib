package librelib.spec;

import java.util.List;
import java.util.stream.Collectors;

/** A spec that cannot be read or built (CLI exit code 1). Carries every problem found. */
public class SpecException extends Exception {

    private final List<SpecProblem> problems;

    public SpecException(List<SpecProblem> problems) {
        super(problems.stream().map(SpecProblem::toString).collect(Collectors.joining("\n")));
        this.problems = List.copyOf(problems);
    }

    public SpecException(String path, String message) {
        this(List.of(SpecProblem.error(path, message)));
    }

    public List<SpecProblem> problems() {
        return problems;
    }
}
