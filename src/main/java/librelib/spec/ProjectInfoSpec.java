package librelib.spec;

/**
 * Project information (File &gt; Project Information).
 *
 * @param name    project name (required)
 * @param manager project manager
 * @param start   project start, {@code 2026-10-06T08:00} or {@code 2026-10-06} (= 08:00); required. Scheduling is
 *                forward from this date.
 * @param notes   project notes
 */
public record ProjectInfoSpec(String name, String manager, String start, String notes) {}
