package librelib.spec;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The spec's resources in row order, and ref resolution for {@code assign}: {@code key} | exact unique name |
 * {@code #row} (the resource sheet's ID).
 */
public final class ResourceRefs {

    /** One resource: its spec, its path ({@code resources[2]}) and its 1-based row. */
    public record Entry(ResourceSpec spec, String path, int row) {
        public String label() {
            return spec.key() != null ? spec.key() : "\"" + spec.name() + "\"";
        }
    }

    /** Result of a resolution: the entry, or why the ref does not resolve. */
    public record Resolved(Entry entry, String error) {}

    /** An assignment resolved to its resource, with the units as written (see {@link Syntax#assignmentParts}). */
    public record ResolvedAssignment(Entry entry, Syntax.Assignment parts, String error) {}

    private final List<Entry> entries = new ArrayList<>();
    private final Map<String, Entry> byKey = new HashMap<>();
    private final Map<String, List<Entry>> byName = new HashMap<>();

    public ResourceRefs(List<ResourceSpec> resources) {
        for (int i = 0; i < resources.size(); i++) {
            ResourceSpec r = resources.get(i);
            if (r == null) {
                continue;
            }
            Entry e = new Entry(r, "resources[" + i + "]", entries.size() + 1);
            entries.add(e);
            if (r.key() != null) {
                byKey.putIfAbsent(r.key(), e);
            }
            if (r.name() != null) {
                byName.computeIfAbsent(r.name().strip(), k -> new ArrayList<>()).add(e);
            }
        }
    }

    public List<Entry> entries() {
        return List.copyOf(entries);
    }

    public Resolved resolve(String ref) {
        if (ref == null || ref.isBlank()) {
            return new Resolved(null, "empty resource ref");
        }
        String r = ref.strip();
        Entry e = byKey.get(r);
        if (e != null) {
            return new Resolved(e, null);
        }
        if (r.matches("#\\d+")) {
            int row = Integer.parseInt(r.substring(1));
            if (row >= 1 && row <= entries.size()) {
                return new Resolved(entries.get(row - 1), null);
            }
            return new Resolved(null, "no resource in row " + row + " (the spec has " + entries.size()
                    + " resources)");
        }
        List<Entry> named = byName.getOrDefault(r, List.of());
        if (named.size() == 1) {
            return new Resolved(named.get(0), null);
        }
        if (named.size() > 1) {
            return new Resolved(null, "\"" + r + "\" matches " + named.size() + " resources; give them keys");
        }
        return new Resolved(null, "unknown resource \"" + r + "\" (not a key, an exact name or #row under resources)");
    }

    /**
     * {@code ba}, {@code ba 50%}, {@code kit 2}. The whole text is tried as a ref first, so that a resource named
     * "Сервер 2" can be assigned by name.
     */
    public ResolvedAssignment resolveAssignment(String text) {
        Resolved whole = resolve(text);
        if (whole.entry() != null) {
            return new ResolvedAssignment(whole.entry(), new Syntax.Assignment(text.strip(), null, false), null);
        }
        Syntax.Assignment parts = Syntax.assignmentParts(text);
        if (parts.amount() == null) {
            return new ResolvedAssignment(null, parts, whole.error());
        }
        Resolved r = resolve(parts.ref());
        return new ResolvedAssignment(r.entry(), parts, r.error());
    }
}
