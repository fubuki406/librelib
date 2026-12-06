package librelib.spec;

/**
 * A task's scheduling constraint (Task Information &gt; Advanced: Constraint type and date), M7.
 *
 * @param type {@code asap} (ProjectLibre's default), {@code alap}, {@code must_start_on}, {@code must_finish_on},
 *             {@code start_no_earlier_than}, {@code start_no_later_than}, {@code finish_no_earlier_than},
 *             {@code finish_no_later_than}
 * @param date required for every type except {@code asap} and {@code alap}: {@code 2026-10-23T08:00}; a date alone
 *             means 08:00 for the start types and 17:00 for the finish types
 */
public record ConstraintSpec(String type, String date) {}
