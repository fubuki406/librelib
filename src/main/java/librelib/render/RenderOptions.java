package librelib.render;

import librelib.report.Period;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

/**
 * What to draw and how. Plain values only (no ProjectLibre types), so the CLI can build it without the engine.
 *
 * @param view       the diagram
 * @param columns    Gantt table columns (column keys, see {@link GanttDiagram#FIELD_IDS}); empty = the default set
 * @param from       Gantt time window start (wall clock); null = just before the earliest task
 * @param to         Gantt time window end; null = just after the latest finish
 * @param scale      Gantt timescale
 * @param zoom       network/WBS zoom step, -3 … 2 (0 = the GUI's default)
 * @param maxWidth   maximum page width in pixels at 96 dpi; 0 = one page, however wide
 * @param dpi        PNG resolution; the image gets {@code dpi / 96} times the pixels and records the dpi, so it keeps
 *                   its physical size in a document. SVG ignores it.
 * @param dateFormat {@link java.text.SimpleDateFormat} pattern for dates in cells and boxes; null = ProjectLibre's
 * @param boxWidth   network/WBS box width in pixels at zoom 0; 0 = ProjectLibre's (PERT 200, WBS 170)
 * @param by         usage views: the periods (day, week, month); null = by the length of the range ({@link Period#auto})
 * @param resources  resource-chart and resource-usage: the resources to draw (key, exact name or {@code #row});
 *                   empty = every work resource (the chart: every one with work in the range)
 */
public record RenderOptions(View view, List<String> columns, LocalDateTime from, LocalDateTime to, Scale scale,
                            int zoom, int maxWidth, int dpi, String dateFormat, int boxWidth,
                            Period by, List<String> resources) {

    public static final int MIN_ZOOM = -3;
    public static final int MAX_ZOOM = 2;
    public static final int BASE_DPI = 96;

    public enum View {
        gantt, tracking_gantt, network, wbs, rbs, resource_sheet, resource_chart, resource_usage, task_usage;

        /** Drawn by ProjectLibre's network renderer (boxes): PERT, WBS, RBS. */
        public boolean isNetwork() {
            return this == network || this == wbs || this == rbs;
        }

        /** Needs the file's resources. */
        public boolean isResourceView() {
            return this == rbs || this == resource_sheet || this == resource_chart || this == resource_usage;
        }

        /** Drawn by librelib from the timephased work (docs/decisions.md D53): histogram and usage tables. */
        public boolean isUsage() {
            return this == resource_chart || this == resource_usage || this == task_usage;
        }

        /** The name on the command line: {@code resource-sheet}. */
        public String cliName() {
            return name().replace('_', '-');
        }

        /** {@code resource-sheet}, {@code resource_sheet}, {@code Gantt}, … */
        public static View parse(String text) {
            String s = text.trim().toLowerCase(Locale.ROOT).replace('-', '_');
            for (View v : values()) {
                if (v.name().equals(s)) {
                    return v;
                }
            }
            throw new IllegalArgumentException("unknown view \"" + text + "\"; use gantt, tracking-gantt, network, wbs,"
                    + " rbs, resource-sheet, resource-chart, resource-usage or task-usage");
        }
    }

    /**
     * Gantt timescales, mapped to ProjectLibre's zoom steps (configuration.xml {@code <timescales>}): the lower row
     * of the header / the upper row.
     */
    public enum Scale {
        /** 6-hour ticks / days. */
        hours(1),
        /** days / weeks: the GUI's default. */
        days(2),
        /** weeks / months. */
        weeks(4),
        /** months / quarters. */
        months(5),
        /** quarters / years. */
        quarters(7);

        /** Index into ProjectLibre's timescale list. */
        public final int index;

        Scale(int index) {
            this.index = index;
        }

        public static Scale parse(String text) {
            try {
                return valueOf(text.trim().toLowerCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("unknown scale \"" + text + "\"; use one of "
                        + List.of(values()));
            }
        }
    }

    public RenderOptions {
        columns = columns == null ? List.of() : List.copyOf(columns);
        resources = resources == null ? List.of() : List.copyOf(resources);
        if (!resources.isEmpty() && view != null && view != View.resource_chart && view != View.resource_usage) {
            throw new IllegalArgumentException("--resource goes with the resource-chart and resource-usage views");
        }
        if (by != null && view != null && !view.isUsage()) {
            throw new IllegalArgumentException("--by goes with the resource-chart, resource-usage and task-usage views");
        }
        if (view == null) {
            throw new IllegalArgumentException("a view is required");
        }
        if (scale == null) {
            scale = Scale.days;
        }
        if (zoom < MIN_ZOOM || zoom > MAX_ZOOM) {
            throw new IllegalArgumentException("zoom must be between " + MIN_ZOOM + " and " + MAX_ZOOM + ": " + zoom);
        }
        if (maxWidth < 0) {
            throw new IllegalArgumentException("width must not be negative: " + maxWidth);
        }
        if (dpi < 24 || dpi > 1200) {
            throw new IllegalArgumentException("dpi must be between 24 and 1200: " + dpi);
        }
        if (boxWidth != 0 && (boxWidth < 60 || boxWidth > 1000)) {
            throw new IllegalArgumentException("box width must be between 60 and 1000: " + boxWidth);
        }
        if (from != null && to != null && (view != null && view.isUsage() ? to.isBefore(from) : !from.isBefore(to))) {
            // usage views take days, both inclusive: one day is a valid range
            throw new IllegalArgumentException("--from must be before --to");
        }
    }

    /** Defaults for {@code view}: GUI columns minus the indicators, days scale, zoom 0, one page, 96 dpi. */
    public static RenderOptions of(View view) {
        return new RenderOptions(view, List.of(), null, null, Scale.days, 0, 0, BASE_DPI, null, 0, null, List.of());
    }

    public RenderOptions withMaxWidth(int px) {
        return new RenderOptions(view, columns, from, to, scale, zoom, px, dpi, dateFormat, boxWidth, by, resources);
    }

    public RenderOptions withDpi(int newDpi) {
        return new RenderOptions(view, columns, from, to, scale, zoom, maxWidth, newDpi, dateFormat, boxWidth, by, resources);
    }

    public RenderOptions withColumns(List<String> cols) {
        return new RenderOptions(view, cols, from, to, scale, zoom, maxWidth, dpi, dateFormat, boxWidth, by, resources);
    }

    public RenderOptions withWindow(LocalDateTime start, LocalDateTime end) {
        return new RenderOptions(view, columns, start, end, scale, zoom, maxWidth, dpi, dateFormat, boxWidth, by, resources);
    }

    public RenderOptions withScale(Scale s) {
        return new RenderOptions(view, columns, from, to, s, zoom, maxWidth, dpi, dateFormat, boxWidth, by, resources);
    }

    public RenderOptions withZoom(int z) {
        return new RenderOptions(view, columns, from, to, scale, z, maxWidth, dpi, dateFormat, boxWidth, by, resources);
    }

    public RenderOptions withBoxWidth(int px) {
        return new RenderOptions(view, columns, from, to, scale, zoom, maxWidth, dpi, dateFormat, px, by, resources);
    }

    public RenderOptions withBy(Period p) {
        return new RenderOptions(view, columns, from, to, scale, zoom, maxWidth, dpi, dateFormat, boxWidth, p, resources);
    }

    public RenderOptions withResources(List<String> refs) {
        return new RenderOptions(view, columns, from, to, scale, zoom, maxWidth, dpi, dateFormat, boxWidth, by, refs);
    }

    public RenderOptions withDateFormat(String pattern) {
        return new RenderOptions(view, columns, from, to, scale, zoom, maxWidth, dpi, pattern, boxWidth, by, resources);
    }
}
