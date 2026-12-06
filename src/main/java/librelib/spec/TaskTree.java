package librelib.spec;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The spec's tasks flattened in outline order, with their spec paths and row numbers, and ref resolution
 * ({@code key} | exact unique name | {@code #row}).
 */
public final class TaskTree {

    /** One task: its spec, its path ({@code tasks[1].children[0]}), its 1-based row and its parent (or null). */
    public static final class Node {
        public final TaskSpec spec;
        public final String path;
        public final int row;
        public final Node parent;
        public final int level;

        Node(TaskSpec spec, String path, int row, Node parent) {
            this.spec = spec;
            this.path = path;
            this.row = row;
            this.parent = parent;
            this.level = parent == null ? 0 : parent.level + 1;
        }

        /** True if {@code other} is this node's parent, grandparent, … */
        public boolean isDescendantOf(Node other) {
            for (Node p = parent; p != null; p = p.parent) {
                if (p == other) {
                    return true;
                }
            }
            return false;
        }

        public String label() {
            return spec.key() != null ? spec.key() : "\"" + spec.name() + "\"";
        }
    }

    private final List<Node> nodes = new ArrayList<>();
    private final Map<String, Node> byKey = new HashMap<>();
    private final Map<String, List<Node>> byName = new HashMap<>();

    public TaskTree(List<TaskSpec> tasks) {
        add(tasks, "tasks", null);
        for (Node n : nodes) {
            if (n.spec.key() != null) {
                byKey.putIfAbsent(n.spec.key(), n);
            }
            if (n.spec.name() != null) {
                byName.computeIfAbsent(n.spec.name(), k -> new ArrayList<>()).add(n);
            }
        }
    }

    private void add(List<TaskSpec> tasks, String prefix, Node parent) {
        for (int i = 0; i < tasks.size(); i++) {
            TaskSpec t = tasks.get(i);
            String path = prefix + "[" + i + "]";
            if (t == null) {
                continue;
            }
            Node n = new Node(t, path, nodes.size() + 1, parent);
            nodes.add(n);
            add(t.children(), path + ".children", n);
        }
    }

    /** All tasks in outline order. */
    public List<Node> nodes() {
        return Collections.unmodifiableList(nodes);
    }

    /** Result of {@link #resolve}: the node, or why the ref does not resolve. */
    public record Resolved(Node node, String error) {}

    public Resolved resolve(String ref) {
        if (ref == null || ref.isBlank()) {
            return new Resolved(null, "empty ref");
        }
        Node n = byKey.get(ref);
        if (n != null) {
            return new Resolved(n, null);
        }
        if (ref.matches("#\\d+")) {
            int row = Integer.parseInt(ref.substring(1));
            if (row >= 1 && row <= nodes.size()) {
                return new Resolved(nodes.get(row - 1), null);
            }
            return new Resolved(null, "no task in row " + row + " (the spec has " + nodes.size() + " tasks)");
        }
        List<Node> named = byName.getOrDefault(ref, List.of());
        if (named.size() == 1) {
            return new Resolved(named.get(0), null);
        }
        if (named.size() > 1) {
            return new Resolved(null, "\"" + ref + "\" matches " + named.size() + " tasks; give them keys");
        }
        return new Resolved(null, "unknown task \"" + ref + "\" (not a key, an exact name or #row)");
    }
}
