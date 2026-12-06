package librelib.spec;

/**
 * A row of the resource sheet (Lab 3). Field names follow the GUI's Resource Sheet columns.
 *
 * @param key           stable identifier used by {@code assign} and later change sets; stored in Text30 (D15)
 * @param name          resource name (required)
 * @param type          {@code work} (default: people, workplaces) or {@code material} (sensors, licences, hosting)
 * @param initials      initials; ProjectLibre's default is the first letter of the name
 * @param group         group (free text, e.g. a role or "Обладнання")
 * @param email         e-mail address
 * @param materialLabel material resources only: the unit shown after quantities ({@code компл.}, {@code шт.})
 * @param maxUnits      work resources only: maximum units, {@code 100%} (default), {@code 50%}, {@code 200%}
 * @param standardRate  standard rate: work {@code 550/h} (also {@code /min /d /w /mo}; no unit = per hour),
 *                      material a price per unit ({@code 120})
 * @param overtimeRate  work resources only: overtime rate, same syntax
 * @param costPerUse    one-off cost each time the resource is used
 * @param accrueAt      when the cost is incurred: {@code prorated} (default), {@code start}, {@code end}
 * @param calendar      work resources only: base calendar; default the project's calendar
 * @param notes         resource notes
 */
public record ResourceSpec(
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

    @com.fasterxml.jackson.annotation.JsonIgnore
    public boolean isMaterial() {
        return "material".equalsIgnoreCase(type == null ? "" : type.strip());
    }
}
