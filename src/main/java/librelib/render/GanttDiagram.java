package librelib.render;

import com.projectlibre1.configuration.Configuration;
import com.projectlibre1.configuration.Dictionary;
import com.projectlibre1.field.Field;
import com.projectlibre1.graphic.configuration.SpreadSheetCategories;
import com.projectlibre1.graphic.configuration.SpreadSheetFieldArray;
import com.projectlibre1.offline_graphics.GanttSVGRenderer;
import com.projectlibre1.pm.graphic.gantt.GanttRenderer;
import com.projectlibre1.pm.graphic.model.cache.GraphicNode;
import com.projectlibre1.pm.graphic.model.cache.NodeModelCache;
import com.projectlibre1.pm.graphic.model.cache.NodeModelCacheFactory;
import com.projectlibre1.pm.graphic.model.cache.ReferenceNodeModelCache;
import com.projectlibre1.pm.graphic.spreadsheet.SpreadSheetParamsImpl;
import com.projectlibre1.pm.graphic.spreadsheet.SpreadSheetRenderer;
import com.projectlibre1.pm.graphic.spreadsheet.SpreadSheetUtils;
import com.projectlibre1.pm.graphic.spreadsheet.renderer.FontManager;
import com.projectlibre1.pm.graphic.spreadsheet.renderer.OfflineRenderer;
import com.projectlibre1.pm.graphic.timescale.CoordinatesConverter;
import com.projectlibre1.pm.task.Project;
import com.projectlibre1.pm.task.Task;
import com.projectlibre1.print.FooterRenderer;
import com.projectlibre1.strings.Messages;
import com.projectlibre1.timescale.TimeScale;
import com.projectlibre1.timescale.TimeScaleManager;
import com.projectlibre1.util.DateTime;
import librelib.engine.Fields;
import librelib.engine.Times;

import javax.swing.table.TableColumn;
import java.awt.Component;
import java.awt.Font;
import java.awt.font.FontRenderContext;
import java.awt.Graphics2D;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * The Gantt chart (task table + bars) drawn by ProjectLibre's own print renderer, {@link GanttSVGRenderer}, set up
 * the way the GUI's File &gt; Print does it ({@code PrintDocumentFactory}), plus three things the GUI takes from
 * the screen: the columns, their widths (fitted to the content here), and the time window.
 */
final class GanttDiagram implements Diagram {

    /** Column keys accepted by {@code --columns}, with ProjectLibre's field ids. Other {@code Field.*} ids work too. */
    static final Map<String, String> FIELD_IDS = new LinkedHashMap<>();

    static {
        for (String camel : List.of("indicators", "name", "duration", "start", "finish", "predecessors",
                "successors", "resourceNames", "wbs", "notes", "work", "cost", "percentComplete", "totalSlack",
                "freeSlack", "critical", "actualStart", "actualFinish", "uniqueId", "baselineStart", "baselineFinish",
                "baselineDuration", "baselineWork", "baselineCost", "actualCost", "remainingCost", "actualWork",
                "remainingWork", "constraintType", "constraintDate", "deadline")) {
            FIELD_IDS.put(snake(camel), "Field." + camel);
        }
    }

    static final List<String> DEFAULT_COLUMNS = List.of("name", "duration", "start", "finish", "predecessors");

    /** Columns of the tracking Gantt (M7): progress, and the current dates next to the baseline ones. */
    static final List<String> TRACKING_COLUMNS = List.of("name", "percent_complete", "start", "finish", "baseline_start",
            "baseline_finish");

    /** Columns are never wider than this; longer texts end in "…" as in the GUI. */
    static final int MAX_COLUMN_WIDTH = 480;
    /** Room around the measured text (the GUI's cells have a 1 px border and a little padding). */
    static final int COLUMN_PADDING = 6;
    /** Days of empty timeline before the first task and after the last one, by default. */
    static final int DAYS_BEFORE = 1;
    static final int DAYS_AFTER = 3;

    private final WindowedGantt renderer;
    private final SpreadSheetParamsImpl params;

    /**
     * Columns of the resource sheet (the GUI's Resource Sheet without Indicators, User Role, RBS, E-mail and User
     * Account; the same columns as the Lab 3 screenshot), and their short keys.
     */
    static final List<String> RESOURCE_COLUMNS = List.of("name", "resource_type", "material_label", "initials",
            "group", "maximum_units", "standard_rate", "overtime_rate", "cost_per_use", "accrue_at", "base_calendar");
    static final Map<String, String> RESOURCE_ALIASES = Map.of(
            "type", "Field.resourceType", "max_units", "Field.maximumUnits", "calendar", "Field.baseCalendar",
            "email", "Field.emailAddress");
    static final List<String> RESOURCE_KEYS = List.of("name", "type", "material_label", "initials", "group",
            "max_units", "standard_rate", "overtime_rate", "cost_per_use", "accrue_at", "calendar", "email", "work",
            "cost", "notes");

    private final boolean printGantt;

    GanttDiagram(Project project, RenderOptions options, boolean hasResources) {
        // the GUI's task model: the outline with assignment nodes (DocumentFrame, D61). Summary rows roll % complete up
        // over them, so the table shows what the GUI shows; the "OfflineGantt" filter keeps assignment rows out.
        this(project, options,
                NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "OfflineGantt",
                fieldArray(SpreadSheetCategories.taskSpreadsheetCategory, "Spreadsheet.Task.entry",
                        options.columns().isEmpty()
                                ? options.view() == RenderOptions.View.tracking_gantt ? TRACKING_COLUMNS
                                : defaultColumns(hasResources) : options.columns(), Map.of()),
                true);
    }

    /** The resource sheet: ProjectLibre's print of the Resources view (table only, filter "OfflineResources"). */
    static GanttDiagram resourceSheet(Project project, RenderOptions options) {
        return new GanttDiagram(project, options,
                NodeModelCacheFactory.createResourceNodeModelCache(project.getResourcePool(), project.getResourceModel()),
                "OfflineResources",
                fieldArray(SpreadSheetCategories.resourceSpreadsheetCategory, "Spreadsheet.Resource.entryWorkResources",
                        options.columns().isEmpty() ? RESOURCE_COLUMNS : options.columns(), RESOURCE_ALIASES),
                false);
    }

    private GanttDiagram(Project project, RenderOptions options, ReferenceNodeModelCache ref, String filter,
                         SpreadSheetFieldArray fields, boolean printGantt) {
        this.printGantt = printGantt;
        Window window = window(project, options);

        // Pass 1 lays out the table with ProjectLibre's default widths, only to measure the cells.
        WindowedGantt probe = new WindowedGantt(window);
        probe.init(project, filtered(ref, filter), fields, null, options.scale().index, printGantt);
        List<Integer> widths = fitWidths((SpreadSheetParamsImpl) probe.getParams());

        renderer = new WindowedGantt(window);
        renderer.init(project, filtered(ref, filter), fields, widths, options.scale().index, printGantt);
        params = (SpreadSheetParamsImpl) renderer.getParams();
        params.setSupportLeftAndRightParts(printGantt);
    }

    static List<String> defaultColumns(boolean hasResources) {
        List<String> cols = new ArrayList<>(DEFAULT_COLUMNS);
        if (hasResources) {
            cols.add("resource_names");
        }
        return cols;
    }

    @Override
    public int width() {
        // without the Gantt part the drawing is the table (plus ProjectLibre's 1 px frame)
        return printGantt ? renderer.getCanvasSize().width : params.getSpreadSheetBounds().width;
    }

    @Override
    public int height() {
        return renderer.getCanvasSize().height;
    }

    @Override
    public int fixedLeft() {
        return printGantt ? params.getSpreadSheetBounds().width : 0;
    }

    @Override
    public List<Pages.Span> keepTogether() {
        return List.of();
    }

    @Override
    public void paint(Graphics2D g) {
        renderer.paint(g);
    }

    private static NodeModelCache filtered(ReferenceNodeModelCache ref, String filter) {
        return NodeModelCacheFactory.getInstance().createFilteredCache(ref, filter, null);
    }

    /** The task table's fields: ID (row numbers, always first), then the requested columns. */
    static SpreadSheetFieldArray fieldArray(List<String> keys) {
        return fieldArray(SpreadSheetCategories.taskSpreadsheetCategory, "Spreadsheet.Task.entry", keys, Map.of());
    }

    /** A table's fields: ID (row numbers, always first), then the requested columns. */
    @SuppressWarnings("unchecked") // SpreadSheetFieldArray is a raw ArrayList
    static SpreadSheetFieldArray fieldArray(String category, String spreadsheet, List<String> keys,
                                            Map<String, String> aliases) {
        // A copy of the GUI's default table keeps its cell style (bold summaries).
        SpreadSheetFieldArray base = (SpreadSheetFieldArray) Dictionary.get(category, Messages.getString(spreadsheet));
        SpreadSheetFieldArray fields = (SpreadSheetFieldArray) base.clone();
        fields.clear();
        fields.add(field("Field.id"));
        List<String> unknown = new ArrayList<>();
        for (String key : keys) {
            String k = key.trim();
            String id = aliases.containsKey(k) ? aliases.get(k) : fieldId(key);
            // a resource table takes its own keys (and ProjectLibre ids); a task key there would be an empty column
            boolean resourceTable = !aliases.isEmpty();
            if (resourceTable && !k.startsWith("Field.") && !RESOURCE_KEYS.contains(k) && !RESOURCE_COLUMNS.contains(k)) {
                id = null;
            }
            Field f = id == null ? null : Configuration.getFieldFromId(id);
            if (f == null) {
                unknown.add(key);
            } else if (!"Field.id".equals(id) && !fields.contains(f)) {
                fields.add(f);
            }
        }
        if (!unknown.isEmpty()) {
            throw new IllegalArgumentException("unknown " + (aliases.isEmpty() ? "" : "resource-sheet ") + "column"
                    + (unknown.size() > 1 ? "s " : " ")
                    + String.join(", ", unknown.stream().map(u -> "\"" + u + "\"").toList())
                    + "; use " + String.join(", ", aliases.isEmpty() ? FIELD_IDS.keySet() : RESOURCE_KEYS)
                    + " or a ProjectLibre field id (Field.…)");
        }
        return fields;
    }

    /** {@code resource_names}, {@code resourceNames} and {@code Field.resourceNames} all name the same field. */
    static String fieldId(String key) {
        String k = key.trim();
        if (k.isEmpty()) {
            return null;
        }
        if (k.startsWith("Field.")) {
            return k;
        }
        String mapped = FIELD_IDS.get(k);
        if (mapped != null) {
            return mapped;
        }
        return "Field." + camel(k);
    }

    private static Field field(String id) {
        return Configuration.getFieldFromId(id);
    }

    static String snake(String camel) {
        StringBuilder sb = new StringBuilder();
        for (char c : camel.toCharArray()) {
            if (Character.isUpperCase(c)) {
                sb.append('_').append(Character.toLowerCase(c));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    static String camel(String snake) {
        StringBuilder sb = new StringBuilder();
        boolean up = false;
        for (char c : snake.toCharArray()) {
            if (c == '_' || c == '-') {
                up = true;
            } else {
                sb.append(up ? Character.toUpperCase(c) : c);
                up = false;
            }
        }
        return sb.toString();
    }

    /**
     * Widths that fit every header and cell (as ProjectLibre's own cell renderers lay them out), capped at
     * {@link #MAX_COLUMN_WIDTH}. Index 0 is the ID column, whose width ProjectLibre fixes itself.
     */
    private static List<Integer> fitWidths(SpreadSheetParamsImpl p) {
        SpreadSheetFieldArray fields = p.getFieldArray();
        List<TableColumn> columns = new ArrayList<>();
        for (Iterator<?> it = p.getColumnIterator(); it.hasNext(); ) {
            columns.add((TableColumn) it.next());
        }
        List<Integer> widths = new ArrayList<>();
        widths.add(0);
        for (int col = 1; col < fields.size() && col < columns.size(); col++) {
            Field field = (Field) fields.get(col);
            TableColumn c = columns.get(col);
            int w = 0;
            if (c.getHeaderRenderer() instanceof OfflineRenderer header) {
                w = preferredWidth(header.getComponent(field.getName(), null, field, p));
            }
            OfflineRenderer cell = (OfflineRenderer) c.getCellRenderer();
            for (Iterator<?> rows = p.getCache().getIterator(); rows.hasNext(); ) {
                GraphicNode node = (GraphicNode) rows.next();
                Object value = SpreadSheetUtils.getValueAt(node.getNode(), col, p.getCache(), p.getColumnModel(),
                        p.getFieldContext());
                w = Math.max(w, preferredWidth(cell.getComponent(value, node, field, p)));
            }
            widths.add(Math.min(MAX_COLUMN_WIDTH, w + COLUMN_PADDING));
        }
        return widths;
    }

    private static int preferredWidth(Component c) {
        if (c == null) {
            return 0;
        }
        // ProjectLibre reuses one name-cell panel for all rows. It is never shown, so changing its text and indent
        // does not reach its BoxLayout, which would report the size of an earlier row.
        c.invalidate();
        return c.getPreferredSize().width;
    }

    /**
     * The visible time range, as GMT millis (ProjectLibre's time base; the JVM zone is UTC). With {@code snapFrom}
     * (the default start) the start moves back to the start of the upper header unit (the week, on the days scale)
     * when that is close, so that the first header label is not cut off.
     */
    record Window(long from, long to, boolean snapFrom, List<Label> labels) {}

    /**
     * The text ProjectLibre writes after a bar (resource names; a milestone's date), ending a bar at {@code finish}.
     * The default window is widened so that these labels are not cut off at the right edge.
     */
    record Label(long finish, int widthPx) {}

    /** How far (in pixels) the default start may move back to the start of the upper header unit. */
    static final int SNAP_PX = 120;
    /** Bar end to label start (ganttBarAnnotationXOffset is 12) plus a little air. */
    static final int LABEL_GAP_PX = 18;

    static Window window(Project project, RenderOptions o) {
        long day = 24L * 3600 * 1000;
        long first = project.getEarliestStartingTaskOrStart();
        long last = Math.max(project.getLatestFinishingTask(), first);
        long from = o.from() != null ? Times.toMillis(o.from()) : first - DAYS_BEFORE * day;
        long to = o.to() != null ? Times.toMillis(o.to()) : last + DAYS_AFTER * day;
        if (to <= from) {
            throw new IllegalArgumentException("the time window is empty: --to must be after --from"
                    + " (the project runs " + Times.format(first) + " → "
                    + Times.format(last) + ")");
        }
        return new Window(from, to, o.from() == null, o.to() == null ? labels(project) : List.of());
    }

    /** Bar labels as the Gantt styles define them (view.xml: Annotation.normal / Annotation.milestone). */
    private static List<Label> labels(Project project) {
        Font font = FontManager.getOfflineDefaultFont();
        if (font == null) {
            return List.of();
        }
        Font bold = font.deriveFont(Font.BOLD);
        FontRenderContext frc = new FontRenderContext(null, true, false);
        List<Label> labels = new ArrayList<>();
        for (Iterator<?> it = project.getTaskOutlineIterator(); it.hasNext(); ) {
            Object o = it.next();
            if (!(o instanceof Task t) || t.isSummary()) {
                continue;
            }
            Long finish = Fields.date(t, "Field.finish");
            if (finish == null) {
                continue;
            }
            String text = t.isMilestone() ? "00/00" : Fields.text(t, "Field.resourceNames");
            if (text == null || text.isEmpty()) {
                continue;
            }
            labels.add(new Label(finish, (int) Math.ceil(bold.getStringBounds(text, frc).getWidth())));
        }
        return labels;
    }

    /**
     * {@link GanttSVGRenderer} with a fixed time window. ProjectLibre's own converter always shows the project from
     * 3 days before its start to 30 days after its finish; this one shows {@link Window} (rounded out to whole
     * timescale units, as ProjectLibre does).
     */
    static final class WindowedGantt extends GanttSVGRenderer {
        private final Window window;

        WindowedGantt(Window window) {
            this.window = window;
        }

        /** Same as the superclass, except for the coordinates converter. */
        @Override
        public void init(Project project, NodeModelCache cache, SpreadSheetFieldArray fieldArray,
                         List<Integer> colWidth, int scale, boolean printGantt) {
            this.project = project;
            WindowConverter c = new WindowConverter(project, TimeScaleManager.createInstance());
            if (scale != -1) {
                c.getTimescaleManager().setCurrentScaleIndex(scale);
            }
            c.setWindow(window);
            coord = c;
            params = new SpreadSheetParamsImpl(fieldArray, colWidth, printGantt);
            params.setRowHeight(project.getRowHeight(new TreeSet<Integer>()));
            params.setCache(cache);
            params.setCoord(coord);
            ganttRenderer = new GanttRenderer(params);
            spreadSheetRenderer = new SpreadSheetRenderer(params);
            footerRenderer = new FooterRenderer(params);
            cache.update();
        }
    }

    /** A {@link CoordinatesConverter} whose interval is a given window instead of the project's span + margins. */
    static final class WindowConverter extends CoordinatesConverter {
        private static final long serialVersionUID = 1L;
        private transient Window window;

        WindowConverter(Project project, TimeScaleManager manager) {
            super(project, manager); // calls updateLargeInterval before window is set: the default interval
        }

        void setWindow(Window w) {
            this.window = w;
            updateLargeInterval(false);
        }

        @Override
        protected void updateLargeInterval(boolean event) {
            if (window == null) {
                super.updateLargeInterval(event);
                return;
            }
            Calendar from = DateTime.calendarInstance();
            from.setTimeInMillis(window.from());
            if (window.snapFrom()) {
                TimeScale scale = getTimescaleManager().getScale();
                Calendar upper = (Calendar) from.clone();
                scale.floor2(upper);
                if (scale.toX(window.from() - upper.getTimeInMillis()) <= SNAP_PX) {
                    from = upper;
                }
            }
            long end = window.to();
            TimeScale scale = getTimescaleManager().getScale();
            for (Label l : window.labels()) {
                end = Math.max(end, l.finish() + (long) Math.ceil(scale.toTime(l.widthPx() + LABEL_GAP_PX)));
            }
            Calendar to = DateTime.calendarInstance();
            to.setTimeInMillis(end);
            adaptInterval(from, to, event);
        }
    }
}
