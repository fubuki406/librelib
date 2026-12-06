package librelib.spec;

/**
 * One entry of a change set's {@code resources}: with {@code ref} it updates (or with {@code remove: true} deletes) a
 * resource of the file or one created earlier in the change set; without {@code ref} it adds a row at the end of the
 * resource sheet. The other fields are those of {@link ResourceSpec}; absent fields stay as they are.
 *
 * @param ref    the resource to change: key, exact unique name, or {@code #row} (its row in the file before the
 *               change set)
 * @param remove {@code true} deletes the resource and its assignments
 */
public record ResourceChange(
        String ref,
        Boolean remove,
        String key,
        String name,
        String type,
        String initials,
        String group,
        String email,
        String materialLabel,
        String maxUnits,
        String standardRate,
        String overtimeRate,
        Double costPerUse,
        String accrueAt,
        String calendar,
        String notes) {

    public boolean isRemove() {
        return Boolean.TRUE.equals(remove);
    }

    /** The resource fields in spec form (for the shared checks and setters). */
    public ResourceSpec toSpec() {
        return new ResourceSpec(key, name, type, initials, group, email, materialLabel, maxUnits, standardRate,
                overtimeRate, costPerUse, accrueAt, calendar, notes);
    }

    /** True if any field other than {@code ref} and {@code remove} is given. */
    public boolean hasFields() {
        return key != null || name != null || type != null || initials != null || group != null || email != null
                || materialLabel != null || maxUnits != null || standardRate != null || overtimeRate != null
                || costPerUse != null || accrueAt != null || calendar != null || notes != null;
    }
}
