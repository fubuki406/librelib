package librelib.testing;

import com.projectlibre1.configuration.FieldDictionary;
import com.projectlibre1.field.Field;
import com.projectlibre1.options.CalendarOption;
import com.projectlibre1.pm.calendar.WorkingCalendar;
import com.projectlibre1.pm.graphic.frames.DocumentFrame;
import com.projectlibre1.pm.graphic.frames.GraphicManager;
import com.projectlibre1.pm.graphic.spreadsheet.time.TimeSpreadSheet;
import com.projectlibre1.pm.graphic.spreadsheet.time.TimeSpreadSheetModel;
import com.projectlibre1.pm.resource.Resource;
import com.projectlibre1.pm.task.Project;
import com.projectlibre1.pm.task.Task;
import com.projectlibre1.pm.time.HasStartAndEnd;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

import javax.imageio.ImageIO;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.table.TableCellRenderer;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.Frame;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

/**
 * Opens a {@code .pod} in the real ProjectLibre GUI (its own {@code Main}, its own open path) and records what the
 * GUI shows: the Gantt spreadsheet cells exactly as rendered, the window title, open dialogs, the project calendar and
 * calendar options of the GUI-loaded project, and a screenshot. Needs a display (Xvfb in the Linux container).
 *
 * <p>Usage: {@code GuiProbe FILE.pod OUT.json OUT.png}. Run in its own JVM (it ends the JVM).
 */
public final class GuiProbe {

    /** What the GUI showed. {@code rows} hold the spreadsheet's rendered text per column header. */
    public record Result(
            String title,
            List<String> dialogs,
            List<String> headers,
            List<Map<String, String>> rows,
            int blankRowsBeforeLastTask,
            String calendar,
            double hoursPerDay,
            double hoursPerWeek,
            double daysPerMonth,
            List<String> resourceHeaders,
            List<Map<String, String>> resources,
            List<Map<String, String>> taskModel,
            List<Map<String, String>> resourceModel,
            List<UsageRow> resourceUsage,
            List<UsageRow> taskUsage,
            List<String> trackingHeaders,
            List<Map<String, String>> tracking,
            String error) {}

    /**
     * A row of a GUI usage view (M6): the left spreadsheet's cells by header, and the time grid's non-blank cells by
     * the start of their interval ({@code yyyy-MM-ddTHH:mm} in UTC, how ProjectLibre keeps wall-clock times).
     */
    public record UsageRow(Map<String, String> cells, Map<String, String> hours) {}

    private GuiProbe() {}

    public static void main(String[] args) throws Exception {
        Path pod = Path.of(args[0]).toAbsolutePath();
        Path json = Path.of(args[1]);
        Path png = Path.of(args[2]);
        JsonMapper mapper = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();
        Result result;
        try {
            result = probe(pod, png);
        } catch (Throwable t) {
            result = new Result(null, dialogs(), List.of(), List.of(), 0, null, 0, 0, 0, List.of(), List.of(), List.of(),
                    List.of(), List.of(), List.of(), List.of(), List.of(), t.toString());
        }
        Files.createDirectories(json.toAbsolutePath().getParent());
        Files.writeString(json, mapper.writeValueAsString(result), StandardCharsets.UTF_8);
        Runtime.getRuntime().halt(0); // no shutdown hooks, no "save changes?" prompts
    }

    private static Result probe(Path pod, Path png) throws Exception {
        com.projectlibre1.main.Main.main(new String[] {pod.toString()});

        long deadline = System.currentTimeMillis() + 90_000;
        List<Map<String, String>> previous = null;
        Snapshot snap = null;
        while (System.currentTimeMillis() < deadline) {
            Thread.sleep(1000);
            snap = onEdt(() -> read(TASK_TABLE));
            if (snap.table != null && !snap.rows.isEmpty() && snap.rows.equals(previous)) {
                break; // loaded and stable for a second
            }
            previous = snap == null ? null : snap.rows;
        }
        if (snap == null || snap.table == null || snap.rows.isEmpty()) {
            throw new IllegalStateException("no task spreadsheet with rows appeared within 90 s");
        }
        screenshot(png);
        Snapshot s = snap;
        Snapshot resourceSheet = new Snapshot();
        boolean hasResources = onEdt(() -> !resourceList(GraphicManager.getDocumentFrameInstance().getProject()).isEmpty());
        if (hasResources) {
            resourceSheet = showAndRead("Resources", RESOURCE_TABLE, png, "resources");
            showAndRead("RBS", null, png, "rbs");
        }
        Snapshot r = resourceSheet;
        Result model = onEdt(() -> {
            DocumentFrame frame = GraphicManager.getDocumentFrameInstance();
            Project p = frame == null ? null : frame.getProject();
            CalendarOption o = CalendarOption.getInstance();
            String cal = p == null || p.getWorkCalendar() == null ? null : ((WorkingCalendar) p.getWorkCalendar()).getName();
            return new Result(s.title, dialogs(), s.headers, s.rows, s.blankBeforeLast, cal,
                    o.getHoursPerDay(), o.getHoursPerWeek(), o.getDaysPerMonth(), r.headers, r.rows, taskModel(p),
                    resourceModel(p), List.of(), List.of(), List.of(), List.of(), null);
        });
        // The other views that `librelib render` draws, to compare with its images (M3): <name>.network.png, ….wbs.png
        for (String view : List.of("Network", "WBS")) {
            showAndRead(view, null, png, view.toLowerCase(java.util.Locale.ROOT));
        }
        // M7: the Tracking Gantt (<name>.tracking-gantt.png) and its table, when the project has a baseline
        boolean baseline = onEdt(() -> {
            Project p = GraphicManager.getDocumentFrameInstance().getProject();
            Iterator<Task> it = p.getTaskOutlineIterator();
            while (it.hasNext()) {
                Task t = it.next();
                if (t != null && t.getSnapshot(Integer.valueOf(0)) != null) {
                    return true;
                }
            }
            return false;
        });
        if (baseline) {
            onEdt(GuiProbe::defineTrackingBarStyles);
            Snapshot tracking = showAndRead("TrackingGantt", TRACKING_TABLE, png, "tracking-gantt");
            model = new Result(model.title(), model.dialogs(), model.headers(), model.rows(),
                    model.blankRowsBeforeLastTask(), model.calendar(), model.hoursPerDay(), model.hoursPerWeek(),
                    model.daysPerMonth(), model.resourceHeaders(), model.resources(), model.taskModel(),
                    model.resourceModel(), List.of(), List.of(), tracking.headers, tracking.rows, null);
        }
        if (!hasResources) {
            return model;
        }
        // M6: the usage views and the histogram (<name>.resource-usage.png, .histogram.png, .task-usage.png)
        List<UsageRow> resourceUsage = showUsage("ResourceUsageDetail", png, "resource-usage");
        List<UsageRow> taskUsage = showUsage("TaskUsageDetail", png, "task-usage");
        // the histogram of the busiest resource under Resource Usage, zoomed out to weeks so the whole plan shows
        showUsage("ResourceUsageDetail", png, "resource-usage");
        selectMostWork();
        onEdt(() -> GraphicManager.getDocumentFrameInstance().activateView("Histogram"));
        zoomToWeeks();
        Thread.sleep(2000);
        screenshot(png.resolveSibling(png.getFileName().toString().replaceFirst("\\.png$", "") + ".histogram.png"));
        return new Result(model.title(), model.dialogs(), model.headers(), model.rows(),
                model.blankRowsBeforeLastTask(), model.calendar(), model.hoursPerDay(), model.hoursPerWeek(),
                model.daysPerMonth(), model.resourceHeaders(), model.resources(), model.taskModel(),
                model.resourceModel(), resourceUsage, taskUsage, model.trackingHeaders(), model.tracking(), null);
    }

    private static final class Snapshot {
        JTable table;
        String title;
        List<String> headers = new ArrayList<>();
        List<Map<String, String>> rows = new ArrayList<>();
        int blankBeforeLast;
    }

    /** The task spreadsheet: headers include Name and Duration. */
    private static final Predicate<List<String>> TASK_TABLE = h -> h.contains("Name") && h.contains("Duration");
    /** The Tracking Gantt's table (M7): headers include Name and a % complete column, but no Duration. */
    private static final Predicate<List<String>> TRACKING_TABLE = h -> h.contains("Name") && !h.contains("Duration")
            && h.stream().anyMatch(s -> s.contains("Complete"));
    /** The resource sheet: headers include Name and a rate or the units, but no Duration. */
    private static final Predicate<List<String>> RESOURCE_TABLE = h -> h.contains("Name") && !h.contains("Duration")
            && h.stream().anyMatch(s -> s.contains("Rate") || s.contains("Units"));

    /** Reads the showing spreadsheet whose headers match {@code kind}, without the blank rows at its end. */
    private static Snapshot read(Predicate<List<String>> kind) {
        Snapshot s = new Snapshot();
        for (Window w : Window.getWindows()) {
            if (w instanceof Frame f && f.isShowing() && (s.title == null || !f.getTitle().isBlank())) {
                s.title = f.getTitle();
            }
            for (JTable t : tables(w)) {
                List<String> headers = new ArrayList<>();
                for (int c = 0; c < t.getColumnCount(); c++) {
                    headers.add(String.valueOf(t.getColumnName(c)).strip());
                }
                if (kind.test(headers) && t.isShowing()) {
                    s.table = t;
                    s.headers = headers;
                }
            }
        }
        if (s.table == null) {
            return s;
        }
        int nameCol = s.headers.indexOf("Name");
        List<Map<String, String>> all = new ArrayList<>();
        for (int r = 0; r < s.table.getRowCount(); r++) {
            Map<String, String> row = new LinkedHashMap<>();
            for (int c = 0; c < s.table.getColumnCount(); c++) {
                row.put(s.headers.get(c).isEmpty() ? "#" + c : s.headers.get(c), cellText(s.table, r, c));
            }
            all.add(row);
        }
        int last = -1;
        for (int r = 0; r < all.size(); r++) {
            if (!all.get(r).get(s.headers.get(nameCol)).isBlank()) {
                last = r;
            }
        }
        for (int r = 0; r <= last; r++) {
            if (all.get(r).get(s.headers.get(nameCol)).isBlank()) {
                s.blankBeforeLast++;
            } else {
                s.rows.add(all.get(r));
            }
        }
        return s;
    }

    /**
     * Activates a GUI view, reads its spreadsheet once it is stable (when {@code kind} is given) and keeps a
     * screenshot as {@code <name>.<suffix>.png}.
     */
    private static Snapshot showAndRead(String view, Predicate<List<String>> kind, Path png, String suffix)
            throws Exception {
        boolean shown = onEdt(() -> {
            DocumentFrame frame = GraphicManager.getDocumentFrameInstance();
            return frame != null && frame.activateView(view);
        });
        Snapshot s = new Snapshot();
        if (!shown) {
            return s;
        }
        if (kind != null) {
            List<Map<String, String>> previous = null;
            long deadline = System.currentTimeMillis() + 20_000;
            while (System.currentTimeMillis() < deadline) {
                Thread.sleep(500);
                s = onEdt(() -> read(kind));
                if (s.table != null && !s.rows.isEmpty() && s.rows.equals(previous)) {
                    break;
                }
                previous = s.rows;
            }
        }
        String name = png.getFileName().toString().replaceFirst("\\.png$", "");
        screenshot(png.resolveSibling(name + "." + suffix + ".png"));
        return s;
    }

    /** Activates a usage view, reads it once it is stable and keeps a screenshot as {@code <name>.<suffix>.png}. */
    private static List<UsageRow> showUsage(String view, Path png, String suffix) throws Exception {
        boolean shown = onEdt(() -> {
            DocumentFrame frame = GraphicManager.getDocumentFrameInstance();
            return frame != null && frame.activateView(view);
        });
        List<UsageRow> rows = List.of();
        if (shown) {
            List<UsageRow> previous = null;
            long deadline = System.currentTimeMillis() + 20_000;
            while (System.currentTimeMillis() < deadline) {
                Thread.sleep(500);
                rows = onEdt(GuiProbe::readUsage);
                if (!rows.isEmpty() && rows.equals(previous)) {
                    break;
                }
                previous = rows;
            }
        }
        String name = png.getFileName().toString().replaceFirst("\\.png$", "");
        screenshot(png.resolveSibling(name + "." + suffix + ".png"));
        return rows;
    }

    /**
     * The showing usage view: its spreadsheet (headers include Name and Work) and its time grid
     * ({@link TimeSpreadSheet}), row by row. The grid has a column for every interval of the project's time range,
     * so nothing needs to be scrolled into view; its model keeps each column's interval.
     */
    private static List<UsageRow> readUsage() throws ReflectiveOperationException {
        JTable left = null;
        TimeSpreadSheet grid = null;
        for (Window w : Window.getWindows()) {
            for (JTable t : tables(w)) {
                if (!t.isShowing()) {
                    continue;
                }
                if (t instanceof TimeSpreadSheet ts) {
                    grid = ts;
                } else {
                    List<String> headers = new ArrayList<>();
                    for (int c = 0; c < t.getColumnCount(); c++) {
                        headers.add(String.valueOf(t.getColumnName(c)).strip());
                    }
                    if (headers.contains("Name") && headers.contains("Work")) {
                        left = t;
                    }
                }
            }
        }
        if (left == null || grid == null) {
            return List.of();
        }
        java.lang.reflect.Field f = TimeSpreadSheetModel.class.getDeclaredField("timeIntervals");
        f.setAccessible(true);
        List<?> intervals = (List<?>) f.get(grid.getModel());
        List<String> starts = new ArrayList<>();
        for (int c = 0; c < grid.getColumnCount(); c++) {
            int model = grid.getColumnModel().getColumn(c).getModelIndex();
            HasStartAndEnd interval = model >= 1 && model <= intervals.size()
                    ? (HasStartAndEnd) intervals.get(model - 1) : null;
            starts.add(interval == null ? null : java.time.Instant.ofEpochMilli(interval.getStart())
                    .atZone(java.time.ZoneOffset.UTC).toLocalDateTime().toString());
        }
        List<UsageRow> rows = new ArrayList<>();
        int n = Math.min(left.getRowCount(), grid.getRowCount());
        for (int r = 0; r < n; r++) {
            Map<String, String> cells = new LinkedHashMap<>();
            for (int c = 0; c < left.getColumnCount(); c++) {
                String h = String.valueOf(left.getColumnName(c)).strip();
                cells.put(h.isEmpty() ? "#" + c : h, cellText(left, r, c));
            }
            if (cells.getOrDefault("Name", "").isBlank()) {
                continue; // the GUI's blank rows
            }
            Map<String, String> hours = new LinkedHashMap<>();
            for (int c = 0; c < grid.getColumnCount(); c++) {
                String text = cellText(grid, r, c);
                if (starts.get(c) != null && !text.isBlank()) {
                    hours.put(starts.get(c), text);
                }
            }
            rows.add(new UsageRow(cells, hours));
        }
        return rows;
    }

    /** Zooms the GUI's timescale (shared by all its time views) out until one column is at least a week. */
    private static void zoomToWeeks() throws Exception {
        onEdt(() -> {
            for (Window w : Window.getWindows()) {
                for (JTable t : tables(w)) {
                    if (t.isShowing() && t instanceof TimeSpreadSheet ts) {
                        var coord = ((TimeSpreadSheetModel) ts.getModel()).getCoord();
                        for (int i = 0; i < 4 && coord.getIntervalDuration() < 7 * 24 * 3_600_000L
                                && coord.canZoomOut(); i++) {
                            coord.zoomOut();
                        }
                        return null;
                    }
                }
            }
            return null;
        });
    }

    /** Selects the Resource Usage row with the most work (the busiest resource), for the histogram below it. */
    private static void selectMostWork() throws Exception {
        onEdt(() -> {
            for (Window w : Window.getWindows()) {
                for (JTable t : tables(w)) {
                    if (!t.isShowing() || t instanceof TimeSpreadSheet) {
                        continue;
                    }
                    int work = -1;
                    int name = -1;
                    for (int c = 0; c < t.getColumnCount(); c++) {
                        String h = String.valueOf(t.getColumnName(c)).strip();
                        work = h.equals("Work") ? c : work;
                        name = h.equals("Name") ? c : name;
                    }
                    if (work < 0 || name < 0) {
                        continue;
                    }
                    int best = -1;
                    double most = -1;
                    for (int r = 0; r < t.getRowCount(); r++) {
                        String digits = cellText(t, r, work).replaceAll("[^0-9.]", "");
                        double v = digits.isEmpty() ? 0 : Double.parseDouble(digits);
                        if (v > most) {
                            most = v;
                            best = r;
                        }
                    }
                    if (best >= 0) {
                        t.setRowSelectionInterval(best, best);
                    }
                }
            }
            return null;
        });
    }

    private static List<Resource> resourceList(Project p) {
        List<Resource> result = new ArrayList<>();
        if (p != null) {
            for (Object o : p.getResourcePool().getResourceList()) {
                if (o instanceof Resource r) {
                    result.add(r);
                }
            }
        }
        result.sort(java.util.Comparator.comparingLong(Resource::getId));
        return result;
    }

    private static String field(Object o, String id) {
        Field f = FieldDictionary.getInstance().getFieldFromId(id);
        String s = f == null ? null : f.getText(o, null);
        return s == null ? "" : s.strip();
    }

    /** Cost, work and resource names of every task in the project the GUI loaded (outline order). */
    private static List<Map<String, String>> taskModel(Project p) {
        List<Map<String, String>> result = new ArrayList<>();
        if (p == null) {
            return result;
        }
        Iterator<Task> it = p.getTaskOutlineIterator();
        while (it.hasNext()) {
            Task t = it.next();
            if (t != null) {
                Map<String, String> m = new LinkedHashMap<>();
                m.put("name", t.getName());
                m.put("cost", field(t, "Field.cost"));
                m.put("work", field(t, "Field.work"));
                m.put("resourceNames", field(t, "Field.resourceNames"));
                // M7: progress, baseline, constraint and deadline as the GUI-loaded project has them
                for (String id : List.of("percentComplete", "actualStart", "actualFinish", "actualCost",
                        "remainingCost", "baselineStart", "baselineFinish", "baselineCost", "constraintType",
                        "constraintDate", "deadline")) {
                    m.put(id, field(t, "Field." + id));
                }
                m.put("hasBaseline", String.valueOf(t.getSnapshot(Integer.valueOf(0)) != null));
                result.add(m);
            }
        }
        return result;
    }

    /**
     * Every resource of the project the GUI loaded: its base calendar and that calendar's exception count, which
     * shows whether the GUI linked the resource to the file's calendar or to a same-named built-in one (D40).
     */
    private static List<Map<String, String>> resourceModel(Project p) {
        List<Map<String, String>> result = new ArrayList<>();
        for (Resource r : resourceList(p)) {
            Map<String, String> m = new LinkedHashMap<>();
            m.put("name", r.getName());
            m.put("cost", field(r, "Field.cost"));
            m.put("work", field(r, "Field.work"));
            if (r.getBaseCalendar() instanceof WorkingCalendar c) {
                m.put("calendar", c.getName());
                m.put("calendarExceptions", String.valueOf(exceptionCount(c)));
            }
            result.add(m);
        }
        return result;
    }

    private static int exceptionCount(WorkingCalendar c) {
        int n = 0;
        if (c.getExceptionDays() != null) {
            for (Object d : c.getExceptionDays()) {
                n += d == null ? 0 : 1;
            }
        }
        return n;
    }

    /** The text the renderer paints for a cell (a JLabel-like component's getText), else the value. */
    private static String cellText(JTable t, int r, int c) {
        try {
            TableCellRenderer renderer = t.getCellRenderer(r, c);
            Component comp = t.prepareRenderer(renderer, r, c);
            String text = textOf(comp);
            if (text != null) {
                return text.strip();
            }
        } catch (RuntimeException ignored) {
            // fall back to the model value
        }
        Object v = t.getValueAt(r, c);
        return v == null ? "" : String.valueOf(v).strip();
    }

    private static String textOf(Component comp) {
        try {
            Method m = comp.getClass().getMethod("getText");
            Object v = m.invoke(comp);
            if (v instanceof String s) {
                return s.replaceAll("<[^>]+>", ""); // HTML labels
            }
        } catch (ReflectiveOperationException ignored) {
            // not a text component
        }
        if (comp instanceof Container container) {
            for (Component child : container.getComponents()) {
                String t = textOf(child);
                if (t != null && !t.isBlank()) {
                    return t;
                }
            }
        }
        return null;
    }

    private static List<JTable> tables(Component c) {
        List<JTable> result = new ArrayList<>();
        if (c instanceof JTable t) {
            result.add(t);
        }
        if (c instanceof Container container) {
            for (Component child : container.getComponents()) {
                result.addAll(tables(child));
            }
        }
        return result;
    }

    private static List<String> dialogs() {
        List<String> result = new ArrayList<>();
        for (Window w : Window.getWindows()) {
            if (w instanceof Dialog d && d.isShowing()) {
                result.add(d.getTitle());
            }
        }
        return result;
    }

    /**
     * ProjectLibre 1.9.8's Tracking Gantt asks for the bar style set "Tracking" ({@code
     * DocumentFrame.activateTrackingGanttView}), which its {@code view.xml} does not define: the chart gets
     * {@code null} bar styles and every paint of it throws a NullPointerException on the event thread (D61). To see the
     * view's table and bars at all, the probe registers a copy of the "standard" set under that name first, which is
     * also what the offline renderer and {@code librelib render --view tracking-gantt} draw.
     */
    private static Void defineTrackingBarStyles() {
        if (com.projectlibre1.configuration.Dictionary.get(
                com.projectlibre1.graphic.configuration.BarStyles.category, "Tracking") != null) {
            return null;
        }
        var standard = (com.projectlibre1.graphic.configuration.BarStyles) com.projectlibre1.configuration.Dictionary.get(
                com.projectlibre1.graphic.configuration.BarStyles.category, "standard");
        var tracking = new com.projectlibre1.graphic.configuration.BarStyles();
        tracking.setName("Tracking"); // not setId: it would replace the name with a message lookup
        tracking.setZoomX(standard.getZoomX());
        tracking.setZoomY(standard.getZoomY());
        for (Object row : standard.getRows()) {
            tracking.addStyle((com.projectlibre1.graphic.configuration.BarStyle) row);
        }
        com.projectlibre1.configuration.Dictionary.add(tracking);
        System.out.println("probe: defined bar style set \"Tracking\" as a copy of \"standard\" (missing in view.xml)");
        return null;
    }

    private static void screenshot(Path png) throws Exception {
        Rectangle bounds = onEdt(() -> {
            Rectangle best = null;
            for (Window w : Window.getWindows()) {
                if (w instanceof Frame f && f.isShowing()) {
                    f.setBounds(java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds());
                    f.validate();
                    Rectangle b = f.getBounds();
                    if (best == null || b.width * b.height > best.width * best.height) {
                        best = b;
                    }
                }
            }
            return best;
        });
        Thread.sleep(1500);
        if (bounds == null) {
            return;
        }
        BufferedImage img = new Robot().createScreenCapture(
                onEdt(() -> {
                    for (Window w : Window.getWindows()) {
                        if (w instanceof Frame f && f.isShowing()) {
                            return f.getBounds();
                        }
                    }
                    return bounds;
                }));
        Files.createDirectories(png.toAbsolutePath().getParent());
        ImageIO.write(img, "png", png.toFile());
    }

    private interface EdtCall<T> {
        T call() throws Exception;
    }

    private static <T> T onEdt(EdtCall<T> call) throws Exception {
        AtomicReference<T> value = new AtomicReference<>();
        AtomicReference<Exception> error = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                value.set(call.call());
            } catch (Exception e) {
                error.set(e);
            }
        });
        if (error.get() != null) {
            throw error.get();
        }
        return value.get();
    }
}
