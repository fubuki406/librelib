package librelib.engine;

import com.projectlibre1.datatype.TimeUnit;
import com.projectlibre1.pm.assignment.Assignment;
import com.projectlibre1.pm.assignment.AssignmentService;
import com.projectlibre1.pm.calendar.WorkingCalendar;
import com.projectlibre1.pm.resource.Resource;
import com.projectlibre1.pm.resource.ResourceImpl;
import com.projectlibre1.pm.scheduling.SchedulingType;
import com.projectlibre1.pm.task.NormalTask;
import com.projectlibre1.pm.task.Project;

import java.util.ArrayList;
import java.util.List;

/**
 * Resources and assignments through ProjectLibre's own paths: a new resource-sheet row
 * ({@code ResourcePool.createScriptedResource}) and the Assign Resources dialog ({@code AssignmentService}).
 */
public final class Resources {

    private Resources() {}

    /** A new row at the end of the resource sheet. */
    public static Resource add(Project project, String name) throws EngineException {
        Resource r = project.getResourcePool().createScriptedResource();
        Fields.set(r, "name", name);
        return r;
    }

    /**
     * Sets the resource's base calendar (Resource Information &gt; Base Calendar). ProjectLibre bases new resources on
     * the JVM-wide built-in "Standard", whatever the project uses; librelib passes the project's own calendar
     * instead (D40).
     */
    public static void setBaseCalendar(Resource r, WorkingCalendar calendar) throws EngineException {
        try {
            ((ResourceImpl) r).setBaseCalendar(calendar);
        } catch (Exception e) {
            throw new EngineException("cannot set the base calendar of " + r.getName() + " to " + calendar.getName()
                    + ": " + e.getMessage(), e);
        }
    }

    /** One resource and its units: a fraction for work resources (0.5 = 50 %), a quantity for material ones. */
    public record Unit(Resource resource, double units) {}

    /**
     * Assigns resources to a task the way the Assign Resources dialog does: when the task has no work resource yet,
     * the duration is kept (the dialog switches the task to fixed duration, not effort driven, while it adds the
     * resources, then restores the type). All of a task's resources are added in one go, so a second resource does
     * not halve the duration of an effort-driven task. Material assignments are per use (non-temporal), as in the
     * dialog.
     */
    public static List<Assignment> assign(NormalTask task, List<Unit> units) throws EngineException {
        List<Assignment> result = new ArrayList<>();
        if (units.isEmpty()) {
            return result;
        }
        boolean first = !task.hasRealAssignments() || !task.hasLaborAssignment();
        int type = task.getSchedulingType();
        boolean effortDriven = task.isEffortDriven();
        if (first) {
            task.setSchedulingType(SchedulingType.FIXED_DURATION);
            task.setEffortDriven(false);
        }
        try {
            for (Unit u : units) {
                if (task.findAssignment(u.resource()) != null) {
                    throw new EngineException(u.resource().getName() + " is already assigned to " + task.getName());
                }
                Assignment a = AssignmentService.getInstance()
                        .newAssignment(task, u.resource(), u.units(), 0, task.getProject(), true);
                if (a == null) {
                    throw new EngineException("ProjectLibre refused to assign " + u.resource().getName() + " to "
                            + task.getName());
                }
                if (!u.resource().isLabor()) {
                    a.setRateUnit(TimeUnit.NON_TEMPORAL);
                }
                result.add(a);
            }
        } finally {
            if (first) {
                task.setSchedulingType(type);
                task.setEffortDriven(effortDriven);
            }
        }
        return result;
    }

    /** Removes an assignment (the Assign Resources dialog's Remove). */
    public static void unassign(Assignment a) {
        AssignmentService.getInstance().remove(a, true, a.getTask().getProject(), false);
    }

    /**
     * Changes an assignment's units as typed into the Units cell: a fraction for work resources (0.5 = 50 %), a
     * quantity for material ones. ProjectLibre then follows the task type (fixed units: the duration changes; fixed
     * duration: the work does).
     */
    public static void setUnits(Assignment a, double units) throws EngineException {
        // the Units cell of the Assign Resources dialog (AssignmentEntry.setRate); the units field itself is read-only
        if (a.isLabor()) {
            a.adjustRemainingUnits(units, 0, true, false); // the task type decides what follows (work or duration)
        }
        a.forceUnits(units);
        Assignment.getRateField().fireEvent(a, a, null);
    }

    /** Deletes a resource-sheet row and its assignments. */
    public static void remove(Project project, Resource r) throws EngineException {
        for (Object o : project.getTasks()) {
            if (o instanceof NormalTask t) {
                for (Assignment a : assignments(t)) {
                    if (a.getResource() == r) {
                        unassign(a);
                    }
                }
            }
        }
        com.projectlibre1.grouping.core.model.NodeModel model = project.getResourcePool().getResourceOutline();
        com.projectlibre1.grouping.core.Node node = model.search(r);
        if (node == null) {
            throw new EngineException("resource \"" + r.getName() + "\" is not in the resource sheet");
        }
        model.remove(node, com.projectlibre1.grouping.core.model.NodeModel.NORMAL);
        model.getHierarchy().renumber();
    }

    /** The task's real assignments (not ProjectLibre's placeholder for unassigned tasks), in order. */
    public static List<Assignment> assignments(NormalTask task) {
        List<Assignment> result = new ArrayList<>();
        for (Object o : task.getAssignments()) {
            Assignment a = (Assignment) o;
            if (!a.isDefault()) {
                result.add(a);
            }
        }
        return result;
    }
}
