package librelib.engine;

import com.projectlibre1.exchange.LocalFileImporter;
import com.projectlibre1.grouping.core.hierarchy.NodeHierarchy;
import com.projectlibre1.pm.calendar.WorkingCalendar;
import com.projectlibre1.pm.resource.ResourcePool;
import com.projectlibre1.pm.resource.ResourcePoolFactory;
import com.projectlibre1.pm.task.NormalTask;
import com.projectlibre1.pm.task.Project;
import com.projectlibre1.pm.task.ProjectFactory;
import com.projectlibre1.pm.task.Task;
import com.projectlibre1.server.data.DocumentData;
import com.projectlibre1.undo.DataFactoryUndoController;
import com.projectlibre1.options.CalendarOption;
import com.projectlibre1.util.Environment;
import librelib.spec.SpecValidator;
import librelib.boot.RuntimeSetup;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

/**
 * One ProjectLibre project in memory: create, open and save native {@code .pod} files headlessly.
 *
 * <p>Uses ProjectLibre's own classes, but none of the GUI paths: no {@code ProjectFactory.createProject},
 * no job queue, no XML recovery (all of them need the GUI). See docs/research/feasibility.md §4 for the
 * reasons behind each step.
 */
public final class PodSession {

    /** Separator between the Java object stream and the MS Project XML copy inside a {@code .pod}. */
    static final byte[] XML_SEPARATOR =
            "@@@@@@@@@@ProjectLibreSeparator_MSXML@@@@@@@@@@".getBytes(StandardCharsets.US_ASCII);

    static {
        RuntimeSetup.apply();
    }

    private final Project project;

    private PodSession(Project project) {
        this.project = project;
    }

    /** A new empty project, as File &gt; New would create it (without the GUI's trailing blank rows). */
    public static PodSession create(String name) {
        DataFactoryUndoController undo = new DataFactoryUndoController();
        ResourcePool pool = ResourcePoolFactory.getInstance().createResourcePool(name, undo);
        pool.setLocal(true);
        Project project = Project.createProject(pool, undo);
        undo.setDataFactory(project);
        project.setName(name);
        project.setLocal(true);
        project.setMaster(true); // resources are only serialized for master projects
        project.setInitialized(true);
        // Calendar options (hours per day, …) are per project and saved with it; start from the defaults.
        CalendarOption options = CalendarOption.getNewInstance();
        CalendarOption.setInstance(options);
        project.setCalendarOption(options);
        // A private copy of "Standard": the shared instance must never be edited (see Calendars).
        project.setWorkCalendar(Calendars.copy(Calendars.builtin(SpecValidator.STANDARD), SpecValidator.STANDARD));
        project.getTaskOutline().setDataFactory(project);
        // The GUI keeps blank "void" rows at the end of the outline and re-adds them after edits.
        // Tasks added through the API would land after them (and be hidden far below in the GUI).
        NodeHierarchy hierarchy = project.getTaskOutline().getHierarchy();
        hierarchy.setNbEndVoidNodes(0);
        hierarchy.cleanVoidChildren();
        return new PodSession(project);
    }

    /** Opens a native {@code .pod} through ProjectLibre's binary reader. */
    public static PodSession open(Path file) throws EngineException {
        Path path = file.toAbsolutePath().normalize();
        // Validate first: on a broken binary part ProjectLibre silently falls back to an asynchronous,
        // GUI-dependent XML recovery path that we must not trigger.
        verifyPod(path);
        // Files without saved calendar options use the defaults, not those of an earlier project in this JVM.
        CalendarOption.setInstance(CalendarOption.getNewInstance());
        LocalFileImporter importer = new LocalFileImporter();
        importer.setFileName(path.toString());
        importer.setProjectFactory(ProjectFactory.getInstance());
        try {
            importer.importFile();
        } catch (Exception e) {
            throw new EngineException("ProjectLibre could not read " + path + ": " + e, e);
        }
        Project project = importer.getProject();
        if (project == null) {
            throw new EngineException("ProjectLibre could not read " + path + " (binary part unreadable)");
        }
        project.setLocal(true);
        project.setMaster(true);
        if (project.getCalendarOption() == null) {
            project.setCalendarOption(CalendarOption.getInstance());
        }
        PodSession session = new PodSession(project);
        session.activate();
        session.linkResourceCalendarsToProject();
        return session;
    }

    /**
     * ProjectLibre links a resource's base calendar by name to the first calendar of that name in the JVM (D40). In a
     * fresh JVM that is the file's own; when another file with a calendar of the same name was opened before, it is
     * that file's. A resource on a calendar named like the project calendar gets the project calendar back, so the
     * session shows the file as a fresh JVM (and the GUI) would, whatever was opened before (D48).
     */
    private void linkResourceCalendarsToProject() throws EngineException {
        if (!(project.getWorkCalendar() instanceof WorkingCalendar projectCal) || projectCal.getName() == null) {
            return;
        }
        List<WorkingCalendar> relinked = new ArrayList<>();
        for (com.projectlibre1.pm.resource.Resource r : resources()) {
            if (r.getBaseCalendar() instanceof WorkingCalendar c && c != projectCal
                    && projectCal.getName().equals(c.getName())) {
                Resources.setBaseCalendar(r, projectCal);
                relinked.add(projectCal);
            }
        }
        if (!relinked.isEmpty()) {
            Calendars.invalidateResources(resources(), tasks(), List.of(projectCal));
            recalculate();
        }
    }

    /**
     * Makes this project's calendar options the JVM-wide ones that ProjectLibre parses and formats durations with
     * ("1d" = hours per day). Call before working with a session when several are open in one JVM.
     */
    public void activate() {
        CalendarOption.setInstance(project.getCalendarOption());
    }

    /** The underlying ProjectLibre project (engine and render packages only). */
    public Project project() {
        return project;
    }

    public String name() {
        return project.getName();
    }

    /** Sets the project start (both the stored start and the start constraint used by scheduling). */
    public void setStart(long millis) {
        project.setStartConstraint(millis);
        project.setStart(millis);
    }

    /** Appends a task at the end of the outline, under {@code parent} if given. */
    public NormalTask addTask(String name, Task parent) throws EngineException {
        NormalTask task = project.createScriptedTask();
        Fields.set(task, "name", name);
        if (parent != null) {
            project.setLocalParent(task, parent);
        }
        return task;
    }

    /** All tasks in outline order (blank placeholder rows excluded). */
    public List<Task> tasks() {
        List<Task> result = new ArrayList<>();
        Iterator<Task> it = project.getTaskOutlineIterator();
        while (it.hasNext()) {
            Task t = it.next();
            if (t != null) {
                result.add(t);
            }
        }
        return result;
    }

    public int resourceCount() {
        return resources().size();
    }

    /** All resources in resource-sheet order (by ID). */
    public List<com.projectlibre1.pm.resource.Resource> resources() {
        List<com.projectlibre1.pm.resource.Resource> result = new ArrayList<>();
        for (Object o : project.getResourcePool().getResourceList()) {
            if (o instanceof com.projectlibre1.pm.resource.Resource r) {
                result.add(r);
            }
        }
        result.sort(java.util.Comparator.comparingLong(com.projectlibre1.pm.resource.Resource::getId));
        return result;
    }

    public void recalculate() {
        project.recalculate();
    }

    /**
     * Saves as a native {@code .pod}: recalculates, writes to a temporary file in the target directory,
     * checks it, then replaces the target. An existing target is kept as {@code <name>.pod.bak} when
     * {@code backup} is true.
     */
    public Path save(Path file, boolean backup) throws EngineException {
        Path target = file.toAbsolutePath().normalize();
        Path dir = target.getParent();
        Path tmp = dir.resolve("." + target.getFileName() + "." + UUID.randomUUID() + ".tmp");
        try {
            Files.createDirectories(dir);
            project.setFileName(target.toString());
            project.setLocal(true);
            project.setMaster(true);
            // Blank placeholder rows are a GUI concern; the GUI recreates them on load.
            project.getTaskOutline().getHierarchy().cleanVoidChildren();
            project.recalculate();

            LocalFileImporter exporter = new LocalFileImporter();
            exporter.setFileName(tmp.toString());
            exporter.setProject(project);
            // ProjectLibre saves the calendar options (Project.Workspace) only in GUI mode. Saving touches no
            // GUI state otherwise: the attempt to read the GUI's column layout fails and is skipped (logged).
            Environment.setClientSide(true);
            try {
                exporter.exportFile();
            } finally {
                Environment.setClientSide(false);
            }
            // exportFile() reports errors only by printing them; check the result instead.
            verifyPod(tmp);

            if (backup && Files.exists(target)) {
                Files.copy(target, target.resolveSibling(target.getFileName() + ".bak"),
                        StandardCopyOption.REPLACE_EXISTING);
            }
            try {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
            return target;
        } catch (EngineException e) {
            throw new EngineException("saving " + target + " failed: " + e.getMessage(), e);
        } catch (Exception e) {
            throw new EngineException("saving " + target + " failed: " + e, e);
        } finally {
            try {
                Files.deleteIfExists(tmp);
            } catch (IOException ignored) {
                // best effort
            }
        }
    }

    /**
     * Checks that a file is a readable native {@code .pod}: a Java object stream with ProjectLibre's
     * version string and document data, followed by the XML copy. Does not build a project.
     */
    static void verifyPod(Path path) throws EngineException {
        if (!Files.isRegularFile(path)) {
            throw new EngineException("file not found: " + path);
        }
        try (InputStream in = new BufferedInputStream(Files.newInputStream(path))) {
            in.mark(8);
            byte[] head = in.readNBytes(5);
            in.reset();
            if (head.length >= 5 && new String(head, StandardCharsets.US_ASCII).equals("<?xml")) {
                throw new EngineException(path + " is an MS Project XML file, not a native ProjectLibre .pod");
            }
            if (head.length < 2 || (head[0] & 0xFF) != 0xAC || (head[1] & 0xFF) != 0xED) {
                throw new EngineException(path + " is not a ProjectLibre .pod file");
            }
            ObjectInputStream ois = new ObjectInputStream(in);
            Object first = ois.readObject();
            Object data = first instanceof String ? ois.readObject() : first;
            if (!(data instanceof DocumentData)) {
                throw new EngineException(path + ": unexpected content " + data.getClass().getName());
            }
            if (!containsSeparator(in)) {
                throw new EngineException(path + ": the MS Project XML part is missing (incomplete write?)");
            }
        } catch (EngineException e) {
            throw e;
        } catch (Exception e) {
            throw new EngineException(path + ": unreadable ProjectLibre data (" + e + ")", e);
        }
    }

    private static boolean containsSeparator(InputStream in) throws IOException {
        int matched = 0;
        int b;
        while ((b = in.read()) != -1) {
            if (b == (XML_SEPARATOR[matched] & 0xFF)) {
                if (++matched == XML_SEPARATOR.length) {
                    return true;
                }
            } else {
                matched = b == (XML_SEPARATOR[0] & 0xFF) ? 1 : 0;
            }
        }
        return false;
    }
}
