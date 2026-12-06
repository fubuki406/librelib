package librelib.spec;

/**
 * Changes to the project information in a change set; absent fields stay as they are.
 *
 * @param name    new project name
 * @param manager project manager
 * @param start   project start ({@code 2026-10-06T08:00} or {@code 2026-10-06} = 08:00)
 * @param notes   project notes
 */
public record ProjectChange(String name, String manager, String start, String notes) {}
