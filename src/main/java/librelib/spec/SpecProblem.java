package librelib.spec;

/**
 * One finding about a spec: where ({@code tasks[3].children[0].duration}) and what.
 *
 * @param error {@code false} for a warning (the spec can still be built)
 */
public record SpecProblem(boolean error, String path, String message) {

    public static SpecProblem error(String path, String message) {
        return new SpecProblem(true, path, message);
    }

    public static SpecProblem warning(String path, String message) {
        return new SpecProblem(false, path, message);
    }

    @Override
    public String toString() {
        return (error ? "error: " : "warning: ") + (path.isEmpty() ? "" : path + ": ") + message;
    }
}
