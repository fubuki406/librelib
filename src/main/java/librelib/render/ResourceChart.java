package librelib.render;

import librelib.report.Period;
import librelib.report.Usage;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Stroke;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * {@code render --view resource-chart}: the Lab 4 resource histogram (the GUI's Histogram / Charts view), one panel
 * per work resource (docs/decisions.md D53). Bars are the hours of work per period: blue up to what the resource can
 * work, red above it. The green step line is what it can work (max units × its calendar's working time), periods with
 * an over-allocation have a pink background, and non-working periods a grey one.
 */
final class ResourceChart implements Periodic {

    private static final int AXIS = 64;
    private static final int RIGHT = 16;
    private static final int TOP = 8;
    private static final int LEGEND = 24;
    private static final int TITLE_ROW = 24;
    private static final int PLOT = 170;
    private static final int LABEL_ROW = 16;
    private static final int PANEL_GAP = 18;

    private final Usage usage;
    private final List<Usage.ResourceUsage> resources;
    private final Period by;
    private final int column;
    /** The title, wrapped to the plot width (at least {@link UsageLayout#MIN_WRAP}). */
    private final List<String> captionLines;
    /** The legend items (indices into {@link #LEGEND_TEXT}) of each legend row. */
    private final List<List<Integer>> legendRows = new ArrayList<>();
    /** Top of each resource's hour scale, from the whole range, so that every page uses the same scale. */
    private final Map<Long, Double> scale;

    ResourceChart(Usage usage, List<String> refs, String caption, Map<Long, Double> scale) {
        this.usage = usage;
        this.resources = UsageLayout.select(usage, refs, true);
        if (resources.isEmpty()) {
            throw new IllegalArgumentException("no work resource has work between " + usage.periods().get(0)
                    + " and the end of the range: nothing to draw");
        }
        this.by = Period.parse(usage.by());
        this.column = switch (by) {
            case day -> 18;
            case week -> 44;
            case month -> 60;
        };
        this.scale = scale != null ? scale : maxima(usage);
        int wrap = Math.max(plotWidth(), UsageLayout.MIN_WRAP);
        this.captionLines = UsageLayout.wrap(UsageLayout.TITLE, caption, wrap - 8 - RIGHT);
        List<Integer> row = new ArrayList<>();
        int x = AXIS;
        for (int i = 0; i < LEGEND_TEXT.length; i++) {
            int w = legendItemWidth(i);
            if (!row.isEmpty() && x + w > wrap - RIGHT) {
                legendRows.add(row);
                row = new ArrayList<>();
                x = AXIS;
            }
            row.add(i);
            x += w;
        }
        legendRows.add(row);
    }

    /** Each work resource's highest hours (work or available) in any period. */
    static Map<Long, Double> maxima(Usage usage) {
        Map<Long, Double> result = new HashMap<>();
        for (Usage.ResourceUsage r : usage.resources()) {
            double max = 0;
            for (int i = 0; i < r.work().size(); i++) {
                max = Math.max(max, Math.max(r.work().get(i), r.available().get(i)));
            }
            result.put(r.id(), max);
        }
        return result;
    }

    @Override
    public int fixedWidth() {
        return AXIS + RIGHT;
    }

    @Override
    public int column() {
        return column;
    }

    private int panelHeight() {
        return TITLE_ROW + PLOT + 2 * LABEL_ROW;
    }

    private int plotWidth() {
        return AXIS + usage.periods().size() * column + RIGHT;
    }

    @Override
    public int width() {
        int plot = plotWidth();
        int legend = legendRows.stream().mapToInt(r -> AXIS + r.stream().mapToInt(this::legendItemWidth).sum() + RIGHT)
                .max().orElse(0);
        int title = captionLines.stream().mapToInt(l -> 8 + UsageLayout.width(UsageLayout.TITLE, l) + RIGHT).max()
                .orElse(0);
        int panelTitles = resources.stream().mapToInt(r -> AXIS + UsageLayout.width(UsageLayout.TITLE, title(r)) + RIGHT)
                .max().orElse(0);
        return Math.max(Math.max(plot, legend), Math.max(title, panelTitles));
    }

    @Override
    public int height() {
        return top() + resources.size() * (panelHeight() + PANEL_GAP);
    }

    /** Where the first panel starts: below the title lines and the legend rows. */
    private int top() {
        return TOP + captionLines.size() * TITLE_ROW + legendRows.size() * LEGEND;
    }

    @Override
    public int fixedLeft() {
        return AXIS;
    }

    @Override
    public List<Pages.Span> keepTogether() {
        List<Pages.Span> spans = new ArrayList<>();
        for (int i = 0; i < usage.periods().size(); i++) {
            int x = AXIS + i * column;
            spans.add(new Pages.Span(x + 1, x + column));
        }
        return spans;
    }

    @Override
    public void paint(Graphics2D g) {
        UsageLayout.antialias(g);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, width() + 1, height() + 1);
        for (int i = 0; i < captionLines.size(); i++) {
            UsageLayout.text(g, UsageLayout.TITLE, UsageLayout.TEXT, captionLines.get(i), 8, TOP + i * TITLE_ROW,
                    TITLE_ROW);
        }
        int legendTop = TOP + captionLines.size() * TITLE_ROW;
        for (int i = 0; i < legendRows.size(); i++) {
            paintLegend(g, legendRows.get(i), legendTop + i * LEGEND);
        }
        int y = top();
        for (Usage.ResourceUsage r : resources) {
            paintPanel(g, r, y);
            y += panelHeight() + PANEL_GAP;
        }
    }

    private static final String[] LEGEND_TEXT = {"work", "work above what the resource can do",
            "available (max units × calendar)", "over-allocated period", "non-working"};

    private int legendItemWidth(int i) {
        return 18 + UsageLayout.width(UsageLayout.SMALL, LEGEND_TEXT[i]) + 16;
    }

    private void paintLegend(Graphics2D g, List<Integer> items, int top) {
        int x = AXIS;
        int box = 11;
        int by0 = top + (LEGEND - box) / 2;
        for (int i : items) {
            switch (i) {
                case 0 -> fill(g, UsageLayout.WORK, x, by0, box, box);
                case 1 -> fill(g, UsageLayout.OVER, x, by0, box, box);
                case 2 -> {
                    Stroke s = g.getStroke();
                    g.setStroke(new BasicStroke(2f));
                    g.setColor(UsageLayout.AVAILABLE);
                    g.drawLine(x, by0 + box / 2, x + box, by0 + box / 2);
                    g.setStroke(s);
                }
                case 3 -> outlined(g, UsageLayout.OVER_BACKGROUND, x, by0, box);
                default -> outlined(g, UsageLayout.NON_WORKING, x, by0, box);
            }
            UsageLayout.text(g, UsageLayout.SMALL, UsageLayout.TEXT, LEGEND_TEXT[i], x + 18, top, LEGEND);
            x += legendItemWidth(i);
        }
    }

    private static String title(Usage.ResourceUsage r) {
        return r.name() + ": " + UsageLayout.hours(r.total()) + " h"
                + (r.peak() == null ? "" : ", peak " + r.peak() + " of " + r.maxUnits())
                + (r.overallocated() ? ", over-allocated" : "");
    }

    private void paintPanel(Graphics2D g, Usage.ResourceUsage r, int top) {
        int n = usage.periods().size();
        UsageLayout.text(g, UsageLayout.TITLE, r.overallocated() ? UsageLayout.OVER : UsageLayout.TEXT, title(r), AXIS,
                top, TITLE_ROW);
        int plotTop = top + TITLE_ROW;
        int plotBottom = plotTop + PLOT;
        int left = AXIS;
        int right = AXIS + n * column;

        double max = scale.getOrDefault(r.id(), 0d);
        double step = niceStep(max);
        double top0 = Math.max(step, Math.ceil(max * 1.08 / step) * step);

        // backgrounds: non-working periods, then over-allocated periods
        for (int i = 0; i < n; i++) {
            int x = left + i * column;
            if (r.available().get(i) == 0) {
                fill(g, UsageLayout.NON_WORKING, x, plotTop, column, PLOT);
            }
            if (overallocated(r, i)) {
                fill(g, UsageLayout.OVER_BACKGROUND, x, plotTop, column, PLOT);
            }
        }
        // grid and axis labels
        for (double v = 0; v <= top0 + 1e-9; v += step) {
            int y = plotBottom - (int) Math.round(v / top0 * PLOT);
            g.setColor(UsageLayout.GRID);
            g.drawLine(left, y, right, y);
            UsageLayout.textRight(g, UsageLayout.SMALL, UsageLayout.TEXT, UsageLayout.hours(v) + " h", left - 6,
                    y - 8, 16);
        }
        // bars
        int gap = column >= 30 ? 6 : 3;
        for (int i = 0; i < n; i++) {
            double w = r.work().get(i);
            if (w <= 0) {
                continue;
            }
            double a = r.available().get(i);
            int x = left + i * column + gap / 2;
            int bw = column - gap;
            int yWork = plotBottom - (int) Math.round(w / top0 * PLOT);
            if (w > a + 0.01) {
                int yAvail = plotBottom - (int) Math.round(a / top0 * PLOT);
                fill(g, UsageLayout.WORK, x, yAvail, bw, plotBottom - yAvail);
                fill(g, UsageLayout.OVER, x, yWork, bw, yAvail - yWork);
            } else {
                fill(g, UsageLayout.WORK, x, yWork, bw, plotBottom - yWork);
            }
        }
        // availability: a step line
        Stroke stroke = g.getStroke();
        g.setStroke(new BasicStroke(2f));
        g.setColor(UsageLayout.AVAILABLE);
        int prevY = -1;
        for (int i = 0; i < n; i++) {
            int y = plotBottom - (int) Math.round(r.available().get(i) / top0 * PLOT);
            int x = left + i * column;
            if (prevY >= 0 && prevY != y) {
                g.drawLine(x, prevY, x, y);
            }
            g.drawLine(x, y, x + column, y);
            prevY = y;
        }
        g.setStroke(stroke);
        // frame
        g.setColor(UsageLayout.TEXT);
        g.drawRect(left, plotTop, right - left, PLOT);
        // period labels: the period, and the month (or year) where it changes
        String lastGroup = null;
        for (int i = 0; i < n; i++) {
            String p = usage.periods().get(i);
            int x = left + i * column;
            g.setColor(UsageLayout.GRID);
            g.drawLine(x, plotBottom, x, plotBottom + 4);
            UsageLayout.textCentred(g, UsageLayout.SMALL, UsageLayout.TEXT, UsageLayout.label(usage.by(), p),
                    x + column / 2, plotBottom + 1, LABEL_ROW);
            String group = UsageLayout.group(usage.by(), p);
            if (!group.equals(lastGroup)) {
                g.setColor(UsageLayout.TEXT);
                g.drawLine(x, plotBottom + LABEL_ROW, x, plotBottom + 2 * LABEL_ROW - 2);
                UsageLayout.text(g, UsageLayout.SMALL, UsageLayout.TEXT, group, x + 3, plotBottom + LABEL_ROW,
                        LABEL_ROW);
                lastGroup = group;
            }
        }
    }

    /** True if period {@code i} overlaps one of the resource's over-allocation periods. */
    private boolean overallocated(Usage.ResourceUsage r, int i) {
        if (usage.overallocations() == null) {
            return false;
        }
        LocalDate start = LocalDate.parse(usage.periods().get(i));
        LocalDate end = by.next(start); // exclusive
        for (Usage.Overallocation o : usage.overallocations()) {
            if (o.resourceId() == r.id() && !LocalDate.parse(o.from()).isAfter(end.minusDays(1))
                    && !LocalDate.parse(o.to()).isBefore(start)) {
                return true;
            }
        }
        return false;
    }

    /** 1, 2, 4, 5, 10, 20, 40, 50, … hours: about four to eight grid lines. */
    static double niceStep(double max) {
        if (max <= 0) {
            return 1;
        }
        double raw = max / 5;
        double mag = Math.pow(10, Math.floor(Math.log10(raw)));
        for (double m : new double[] {1, 2, 4, 5, 10}) {
            if (m * mag >= raw) {
                return m * mag;
            }
        }
        return 10 * mag;
    }

    private static void fill(Graphics2D g, Color c, int x, int y, int w, int h) {
        g.setColor(c);
        g.fillRect(x, y, w, h);
    }

    private static void outlined(Graphics2D g, Color c, int x, int y, int box) {
        fill(g, c, x, y, box, box);
        g.setColor(UsageLayout.GRID);
        g.drawRect(x, y, box, box);
    }
}
