package librelib.cli;

/** Process exit codes (docs/architecture.md §10). */
public final class ExitCodes {
    public static final int OK = 0;
    public static final int FINDINGS = 1;
    public static final int ENGINE = 2;

    private ExitCodes() {}
}
