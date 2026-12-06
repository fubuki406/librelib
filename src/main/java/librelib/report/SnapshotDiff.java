package librelib.report;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Field-by-field comparison of two snapshots ({@code librelib diff}): project information, statistics, calendars,
 * tasks and resources. Tasks and resources are matched by name (row numbers and keys differ between files made in
 * the GUI and files made by librelib). Pure Java, so it is unit-testable without ProjectLibre.
 */
public final class SnapshotDiff {

    /** Fields that identify rather than describe, or are free text; never compared. */
    private static final Set<String> IGNORED = Set.of("id", "key", "wbs", "notes", "task_id", "resource_id", "task_key",
            "resource_key");

    /** Fields holding a ";"-separated set whose order carries no meaning (assignment order differs). */
    private static final Set<String> UNORDERED = Set.of("resource_names");

    /** One difference: {@code section} (project, statistics, calendar, task, resource), the item, the field, both values. */
    public record Difference(String section, String item, String field, String left, String right) {}

    private SnapshotDiff() {}

    public static List<Difference> compare(Snapshot a, Snapshot b, Set<String> ignore) {
        List<Difference> out = new ArrayList<>();
        Set<String> skip = new TreeSet<>(IGNORED);
        skip.addAll(ignore);
        flatCompare(out, "project", "", flat(a.project()), flat(b.project()), skip);
        flatCompare(out, "statistics", "", flat(a.statistics()), flat(b.statistics()), skip);
        named(out, "calendar", a.calendars(), b.calendars(), skip);
        named(out, "task", a.tasks(), b.tasks(), skip);
        named(out, "resource", a.resources(), b.resources(), skip);
        return out;
    }

    private static void named(List<Difference> out, String section, Collection<?> left, Collection<?> right,
                              Set<String> skip) {
        Map<String, Map<String, String>> l = byName(left);
        Map<String, Map<String, String>> r = byName(right);
        Set<String> names = new java.util.LinkedHashSet<>(l.keySet());
        names.addAll(r.keySet());
        for (String name : names) {
            if (!r.containsKey(name)) {
                out.add(new Difference(section, name, "(item)", "present", "missing"));
            } else if (!l.containsKey(name)) {
                out.add(new Difference(section, name, "(item)", "missing", "present"));
            } else {
                flatCompare(out, section, name, l.get(name), r.get(name), skip);
            }
        }
    }

    private static Map<String, Map<String, String>> byName(Collection<?> items) {
        Map<String, Map<String, String>> result = new java.util.LinkedHashMap<>();
        if (items != null) {
            for (Object o : items) {
                Map<String, String> f = flat(o);
                result.putIfAbsent(f.getOrDefault("name", "?").strip(), f);
            }
        }
        return result;
    }

    private static void flatCompare(List<Difference> out, String section, String item, Map<String, String> l,
                                    Map<String, String> r, Set<String> skip) {
        Set<String> fields = new TreeSet<>(l.keySet());
        fields.addAll(r.keySet());
        for (String f : fields) {
            String leaf = f.contains(".") ? f.substring(f.lastIndexOf('.') + 1) : f;
            if (skip.contains(f) || skip.contains(leaf)) {
                continue;
            }
            String x = l.get(f);
            String y = r.get(f);
            if (UNORDERED.contains(leaf)) {
                x = sorted(x);
                y = sorted(y);
            }
            if (x == null ? y != null : !x.equals(y)) {
                out.add(new Difference(section, item, f, x == null ? "" : x, y == null ? "" : y));
            }
        }
    }

    private static String sorted(String s) {
        return s == null ? null : String.join(";", new TreeSet<>(List.of(s.split(";"))));
    }

    /** A record (or list of records) as dotted-path → text, through its JSON form. */
    @SuppressWarnings("unchecked")
    private static Map<String, String> flat(Object o) {
        Map<String, String> out = new TreeMap<>();
        if (o != null) {
            flatten(out, "", Json.MAPPER.convertValue(o, Map.class));
        }
        return out;
    }

    private static void flatten(Map<String, String> out, String prefix, Object v) {
        if (v instanceof Map<?, ?> m) {
            m.forEach((k, x) -> flatten(out, prefix.isEmpty() ? String.valueOf(k) : prefix + "." + k, x));
        } else if (v instanceof List<?> list) {
            if (list.stream().anyMatch(x -> x instanceof Map)) {
                for (int i = 0; i < list.size(); i++) {
                    flatten(out, prefix + "[" + i + "]", list.get(i));
                }
            } else {
                out.put(prefix, String.join(", ", list.stream().map(String::valueOf).toList()));
            }
        } else if (v != null) {
            out.put(prefix, String.valueOf(v));
        }
    }

    /** The differences as a table. */
    public static Table table(List<Difference> d, String leftName, String rightName) {
        List<List<String>> rows = new ArrayList<>();
        for (Difference x : d) {
            rows.add(List.of(x.section(), x.item(), x.field(), x.left(), x.right()));
        }
        return new Table("Differences", List.of("Section", "Item", "Field", leftName, rightName), rows);
    }
}
