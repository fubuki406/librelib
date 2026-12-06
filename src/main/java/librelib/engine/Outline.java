package librelib.engine;

import com.projectlibre1.grouping.core.Node;
import com.projectlibre1.grouping.core.hierarchy.NodeHierarchy;
import com.projectlibre1.grouping.core.model.NodeModel;
import com.projectlibre1.pm.task.Project;
import com.projectlibre1.pm.task.Task;

/**
 * Outline edits on an existing project: insert, move and delete tasks the way the GUI's outline does.
 *
 * <p>Moves re-parent the task's node and fire "nodes changed", as the GUI's Indent / Outdent do; ProjectLibre's own
 * listener ({@code Project.nodesChanged}) then updates the summary tasks and reschedules. ProjectLibre's
 * {@code NodeModel.move} is not used: it is a cut and paste, and the cut deletes the task's links (D44).
 */
final class Outline {

    private Outline() {}

    /**
     * Removes the GUI's blank placeholder rows (a file the GUI saved keeps 50 at the end, and blank rows in between),
     * so that new tasks land where they belong and row numbers are task numbers. The GUI adds them back on load.
     */
    static void prepare(Project project) {
        for (NodeHierarchy hierarchy : new NodeHierarchy[] {project.getTaskOutline().getHierarchy(),
                project.getResourcePool().getResourceOutline().getHierarchy()}) {
            hierarchy.setNbEndVoidNodes(0);
            hierarchy.cleanVoidChildren();
            hierarchy.renumber();
        }
    }

    /** True if {@code t} is {@code root} or one of its sub-tasks, at any depth. */
    private static boolean within(Task t, Task root) {
        for (Task c = t; c != null; c = c.getWbsParentTask()) {
            if (c == root) {
                return true;
            }
        }
        return false;
    }

    /** Renumbers the resource sheet: a new resource gets the next row. */
    static void renumberResources(Project project) {
        project.getResourcePool().getResourceOutline().getHierarchy().renumber();
    }

    private static Node node(Project project, Task task) throws EngineException {
        Node node = project.getTaskOutline().search(task);
        if (node == null) {
            throw new EngineException("task \"" + task.getName() + "\" is not in the outline");
        }
        return node;
    }

    /**
     * Moves {@code task} (with its sub-tasks) under {@code parent} (null = top level), right before {@code before}
     * (null = after the last sub-task). Row numbers are renumbered in outline order.
     */
    static void move(Project project, Task task, Task parent, Task before) throws EngineException {
        NodeModel model = project.getTaskOutline();
        NodeHierarchy hierarchy = model.getHierarchy();
        Node node = node(project, task);
        Node parentNode = parent == null ? (Node) hierarchy.getRoot() : node(project, parent);
        node.removeFromParent();
        int index = before == null ? parentNode.getChildCount() : parentNode.getIndex(node(project, before));
        if (index < 0) {
            throw new EngineException("task \"" + before.getName() + "\" is not a sub-task of \""
                    + (parent == null ? "the project" : parent.getName()) + "\"");
        }
        parentNode.insert(node, index);
        hierarchy.renumber();
        hierarchy.fireUpdate(new Node[] {node});
    }

    /**
     * Deletes a task with its sub-tasks, their links and assignments (the GUI's Delete). The assignments are removed
     * first: the outline's delete leaves them in the resources' lists until the file is re-opened, so the resources'
     * work and cost would still count them in this session (D48).
     */
    static void remove(Project project, Task task) throws EngineException {
        Node node = node(project, task);
        for (Object o : project.getTasks()) {
            if (o instanceof com.projectlibre1.pm.task.NormalTask t && within(t, task)) {
                for (com.projectlibre1.pm.assignment.Assignment a : Resources.assignments(t)) {
                    Resources.unassign(a);
                }
            }
        }
        project.getTaskOutline().remove(node, NodeModel.NORMAL);
        project.getTaskOutline().getHierarchy().renumber();
    }
}
