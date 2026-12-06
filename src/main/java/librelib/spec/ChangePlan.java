package librelib.spec;

import java.util.ArrayList;
import java.util.List;

/**
 * A validated change set with every ref resolved: the operations {@code engine.Applier} performs, in order. Tasks and
 * resources are {@link TaskItem} / {@link ResourceItem} objects: rows of the file ({@code row > 0}) or ones the change
 * set creates ({@code row == 0}); the applier maps them to ProjectLibre objects by identity.
 *
 * <p>Order: resource operations, then task structure and field operations (as listed), then assignments, then links.
 * Positions are given as a parent and the sibling to insert before (null = at the end), computed after the moved task
 * has been taken out of its old place.
 */
public final class ChangePlan {

    /** A task of the file or one created by the change set. */
    public static final class TaskItem {
        /** 1-based row in the file before the change set; 0 for a new task. */
        public final int row;
        String key;
        String name;
        TaskItem parent;
        final List<TaskItem> children = new ArrayList<>();
        boolean removed;
        final List<ResourceItem> assigned = new ArrayList<>();
        final List<TaskItem> predecessors = new ArrayList<>();
        /** A zero-duration task (M7), as far as the validator knows. */
        boolean milestone;
        /** % complete as a fraction (M7), as in the file. */
        double percentComplete;
        /** Where its links were set by the change set (for messages), or null. */
        String linksPath;

        TaskItem(int row, String key, String name) {
            this.row = row;
            this.key = key;
            this.name = name;
        }

        public String label() {
            if (key != null) {
                return key;
            }
            return row > 0 ? "#" + row + " (\"" + name + "\")" : "\"" + name + "\"";
        }

        boolean isAncestorOf(TaskItem other) {
            for (TaskItem p = other.parent; p != null; p = p.parent) {
                if (p == this) {
                    return true;
                }
            }
            return false;
        }

        /** The task and all its live sub-tasks, in outline order. */
        public List<TaskItem> withSubTasks() {
            List<TaskItem> all = new ArrayList<>();
            all.add(this);
            for (TaskItem c : children) {
                if (!c.removed) {
                    all.addAll(c.withSubTasks());
                }
            }
            return all;
        }

        /** True if the task has sub-tasks (after the change set). */
        public boolean isSummary() {
            return hasLiveChildren();
        }

        boolean hasLiveChildren() {
            return children.stream().anyMatch(c -> !c.removed);
        }

        @Override
        public String toString() {
            return label();
        }
    }

    /** A resource of the file or one created by the change set. */
    public static final class ResourceItem {
        /** 1-based row in the file before the change set; 0 for a new resource. */
        public final int row;
        String key;
        String name;
        boolean material;
        String calendar;
        boolean removed;

        ResourceItem(int row, String key, String name, boolean material, String calendar) {
            this.row = row;
            this.key = key;
            this.name = name;
            this.material = material;
            this.calendar = calendar;
        }

        public boolean material() {
            return material;
        }

        public String label() {
            if (key != null) {
                return key;
            }
            return row > 0 ? "#" + row + " (\"" + name + "\")" : "\"" + name + "\"";
        }

        @Override
        public String toString() {
            return label();
        }
    }

    // ---------------------------------------------------------------- operations

    public sealed interface ResourceOp permits RemoveResource, CreateResource, UpdateResource {}

    /** Delete a resource and its assignments. */
    public record RemoveResource(ResourceItem resource, String path) implements ResourceOp {}

    /** Add a row at the end of the resource sheet with the entry's fields. */
    public record CreateResource(ResourceItem resource, ResourceChange change, String path) implements ResourceOp {}

    /** Set the given fields. */
    public record UpdateResource(ResourceItem resource, ResourceChange change, String path) implements ResourceOp {}

    public sealed interface TaskOp permits RemoveTask, CreateTask, MoveTask, UpdateTask {}

    /** Delete a task with its sub-tasks (and their links and assignments). */
    public record RemoveTask(TaskItem task, String path) implements TaskOp {}

    /** Create a task under {@code parent} (null = top level), before {@code before} (null = at the end). */
    public record CreateTask(TaskItem task, TaskItem parent, TaskItem before, TaskChange change, String path)
            implements TaskOp {}

    /** Move a task (with its sub-tasks) under {@code parent}, before {@code before} (null = at the end). */
    public record MoveTask(TaskItem task, TaskItem parent, TaskItem before, String path) implements TaskOp {}

    /** Set the task's own fields (key, name, duration, …, type, fixed cost); links and assignments come later. */
    public record UpdateTask(TaskItem task, TaskChange change, String path) implements TaskOp {}

    public enum Mode { REPLACE, ADD, REMOVE }

    /** A resource with its units, as in the spec: a fraction for work resources, a quantity for material ones. */
    public record Units(ResourceItem resource, double units, String path) {}

    /** Assignments of one task: replace the list, add to it, or remove resources from it. */
    public record AssignOp(TaskItem task, Mode mode, List<Units> units, List<ResourceItem> remove, String path) {}

    /** A predecessor with the link's type and lag. */
    public record Link(TaskItem predecessor, Syntax.Link link, String path) {}

    /** Links of one task: replace its predecessors, add some, or remove some. */
    public record LinkOp(TaskItem task, Mode mode, List<Link> links, List<TaskItem> remove, String path) {}

    // ---------------------------------------------------------------- tracking (M7)

    /**
     * Save ({@code save == true}) or clear the baseline of {@code tasks} (each with its sub-tasks), or of every task
     * when {@code tasks} is null.
     */
    public record BaselineOp(boolean save, List<TaskItem> tasks, String path) {}

    /**
     * Update Project: work complete through the end of {@code date} ({@code prorated} or 0%/100% only), or the
     * unfinished work moved after it ({@code reschedule}); for the leaf tasks of {@code tasks}, or every task (null).
     */
    public record UpdateProjectOp(java.time.LocalDate date, boolean reschedule, boolean prorated, List<TaskItem> tasks,
                                  String path) {}

    /** Progress entered on one task: % complete, actual start and finish, a pause (in that order). */
    public record ProgressOp(TaskItem task, TaskChange change, String path) {}

    BaselineOp baseline;
    UpdateProjectOp updateProject;
    final List<ProgressOp> progressOps = new ArrayList<>();

    final List<ResourceOp> resourceOps = new ArrayList<>();
    final List<TaskOp> taskOps = new ArrayList<>();
    final List<AssignOp> assignOps = new ArrayList<>();
    final List<LinkOp> linkOps = new ArrayList<>();
    final List<TaskItem> fileTasks = new ArrayList<>();
    final List<ResourceItem> fileResources = new ArrayList<>();

    ChangePlan() {}

    public List<ResourceOp> resourceOps() {
        return List.copyOf(resourceOps);
    }

    public List<TaskOp> taskOps() {
        return List.copyOf(taskOps);
    }

    public List<AssignOp> assignOps() {
        return List.copyOf(assignOps);
    }

    public List<LinkOp> linkOps() {
        return List.copyOf(linkOps);
    }

    /** The baseline to save or clear, or null. */
    public BaselineOp baseline() {
        return baseline;
    }

    /** Update Project, or null. */
    public UpdateProjectOp updateProject() {
        return updateProject;
    }

    public List<ProgressOp> progressOps() {
        return List.copyOf(progressOps);
    }

    /** The file's tasks in row order (index = row - 1). */
    public List<TaskItem> fileTasks() {
        return List.copyOf(fileTasks);
    }

    /** The file's resources in row order (index = row - 1). */
    public List<ResourceItem> fileResources() {
        return List.copyOf(fileResources);
    }
}
