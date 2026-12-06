package librelib.report;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;

/**
 * Turns a work resource's day-by-day load into over-allocation periods (docs/decisions.md D51). Pure Java.
 *
 * <p>A period is a run of over-allocated days. Days on which the resource neither works nor could work (weekends,
 * holidays of its calendar) do not break a run; any other day does.
 */
public final class Overallocations {

    private Overallocations() {}

    /**
     * @param days every day of the range in date order (non-working days included)
     */
    public static List<Usage.Overallocation> merge(long resourceId, String resourceKey, String resource,
                                                   String maxUnits, List<Usage.DayLoad> days) {
        List<Usage.Overallocation> result = new ArrayList<>();
        List<Usage.DayLoad> run = new ArrayList<>();
        for (Usage.DayLoad d : days) {
            if (d.over()) {
                run.add(d);
            } else if (!run.isEmpty() && !(d.work() == 0 && d.available() == 0)) {
                result.add(period(resourceId, resourceKey, resource, maxUnits, run));
                run = new ArrayList<>();
            }
        }
        if (!run.isEmpty()) {
            result.add(period(resourceId, resourceKey, resource, maxUnits, run));
        }
        return result;
    }

    private static Usage.Overallocation period(long resourceId, String resourceKey, String resource, String maxUnits,
                                               List<Usage.DayLoad> run) {
        double work = 0;
        double available = 0;
        double peak = 0;
        TreeMap<Long, String> tasks = new TreeMap<>();
        for (Usage.DayLoad d : run) {
            work += d.work();
            available += d.available();
            peak = Math.max(peak, d.peak());
            for (int i = 0; i < d.taskIds().size(); i++) {
                tasks.put(d.taskIds().get(i), d.tasks().get(i));
            }
        }
        return new Usage.Overallocation(resourceId, resourceKey, resource, run.get(0).date(),
                run.get(run.size() - 1).date(), run.size(), percent(peak), maxUnits, round(work), round(available),
                List.copyOf(tasks.keySet()), List.copyOf(tasks.values()));
    }

    /** {@code 2.0} → {@code 200%}, {@code 1.375} → {@code 137.5%}. */
    public static String percent(double fraction) {
        double p = Math.round(fraction * 1000) / 10.0;
        return (p == Math.rint(p) ? String.valueOf((long) p) : String.format(Locale.ROOT, "%.1f", p)) + "%";
    }

    /** Hours rounded to 1/100 (ProjectLibre's work is in milliseconds). */
    public static double round(double hours) {
        return Math.round(hours * 100) / 100.0;
    }
}
