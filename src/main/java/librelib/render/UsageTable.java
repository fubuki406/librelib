package librelib.render;

import librelib.report.Usage;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.util.ArrayList;
import java.util.List;

/**
 * {@code render --view resource-usage | task-usage}: ProjectLibre's Resource Usage and Task Usage views as a table
 * image (docs/decisions.md D53). Left: ID, name and total work (and the peak load for resources); right: the hours
 * of every period. Owner rows (a resource, a task) are shaded and bold, the assignment rows under them indented.
 * Resource Usage marks periods in which a resource has more work than it can do in red.
 */
final class UsageTable implements Periodic {

    private static final int ROW = 20;
    private static final int PAD = 6;
    private static final int TOP = 8;
    private static final int TITLE_ROW = 24;
    private static final int MAX_NAME = 420;
    private static final int INDENT = 14;

    /** One table row. {@code over}: per period, more work than available (owner rows of Resource Usage only). */
    private record Row(String id, String name, int indent, boolean owner, String total, String peak,
                       List<Double> work, boolean[] over, boolean[] nonWorking, boolean peakOver) {}

    private final Usage usage;
    private final boolean resourceView;
    private final String caption;
    private final List<Row> rows = new ArrayList<>();
    private final List<String> headers;
    private final int[] leftWidths;
    private final int leftWidth;
    private final int column;

    static UsageTable resources(Usage usage, List<String> refs, String caption) {
        return new UsageTable(usage, true, refs, caption);
    }

    static UsageTable tasks(Usage usage, String caption) {
        return new UsageTable(usage, false, List.of(), caption);
    }

    private UsageTable(Usage usage, boolean resourceView, List<String> refs, String caption) {
        this.usage = usage;
        this.resourceView = resourceView;
        this.caption = caption;
        int n = usage.periods().size();
        if (resourceView) {
            for (Usage.ResourceUsage r : UsageLayout.select(usage, refs, false)) {
                boolean[] over = new boolean[n];
                boolean[] off = new boolean[n];
                for (int i = 0; i < n; i++) {
                    over[i] = r.work().get(i) > r.available().get(i) + 0.01;
                    off[i] = r.available().get(i) == 0;
                }
                rows.add(new Row(String.valueOf(r.id()), r.name(), 0, true, UsageLayout.hours(r.total()),
                        r.peak() == null ? "" : r.peak(), r.work(), over, off, r.overallocated()));
                for (Usage.Line a : r.assignments()) {
                    rows.add(new Row("", a.id() + "  " + a.name(), INDENT, false, UsageLayout.hours(a.total()), "",
                            a.work(), new boolean[n], off, false));
                }
            }
            headers = List.of("ID", "Resource / task", "Work, h", "Peak");
        } else {
            for (Usage.TaskUsage t : usage.tasks()) {
                boolean[] off = new boolean[n];
                rows.add(new Row(String.valueOf(t.id()), t.name(), t.level() * INDENT, true,
                        UsageLayout.hours(t.total()), "", t.work(), new boolean[n], off, false));
                for (Usage.Line a : t.assignments()) {
                    rows.add(new Row("", a.name(), t.level() * INDENT + INDENT, false, UsageLayout.hours(a.total()), "",
                            a.work(), new boolean[n], off, false));
                }
            }
            headers = List.of("ID", "Task / resource", "Work, h");
        }
        if (rows.isEmpty()) {
            throw new IllegalArgumentException("nothing to draw: the " + (resourceView ? "file has no work resources"
                    : "file has no tasks"));
        }
        leftWidths = new int[headers.size()];
        for (int c = 0; c < headers.size(); c++) {
            leftWidths[c] = UsageLayout.width(UsageLayout.BOLD, headers.get(c)) + 2 * PAD;
        }
        for (Row r : rows) {
            Font f = r.owner() ? UsageLayout.BOLD : UsageLayout.FONT;
            leftWidths[0] = Math.max(leftWidths[0], UsageLayout.width(f, r.id()) + 2 * PAD);
            leftWidths[1] = Math.max(leftWidths[1], Math.min(MAX_NAME, UsageLayout.width(f, r.name()) + r.indent()
                    + 2 * PAD));
            leftWidths[2] = Math.max(leftWidths[2], UsageLayout.width(f, r.total()) + 2 * PAD);
            if (resourceView) {
                leftWidths[3] = Math.max(leftWidths[3], UsageLayout.width(f, r.peak()) + 2 * PAD);
            }
        }
        int sum = 0;
        for (int w : leftWidths) {
            sum += w;
        }
        leftWidth = sum;
        int col = UsageLayout.width(UsageLayout.BOLD, "00.00") + 2 * PAD;
        for (Row r : rows) {
            for (double w : r.work()) {
                col = Math.max(col, UsageLayout.width(UsageLayout.BOLD, UsageLayout.hours(w)) + 2 * PAD);
            }
        }
        column = col;
    }

    @Override
    public int fixedWidth() {
        return leftWidth;
    }

    @Override
    public int column() {
        return column;
    }

    @Override
    public int width() {
        return Math.max(leftWidth + usage.periods().size() * column,
                8 + UsageLayout.width(UsageLayout.TITLE, caption) + 8);
    }

    @Override
    public int height() {
        return TOP + TITLE_ROW + 2 * ROW + rows.size() * ROW;
    }

    @Override
    public int fixedLeft() {
        return leftWidth;
    }

    @Override
    public List<Pages.Span> keepTogether() {
        List<Pages.Span> spans = new ArrayList<>();
        for (int i = 0; i < usage.periods().size(); i++) {
            int x = leftWidth + i * column;
            spans.add(new Pages.Span(x + 1, x + column));
        }
        return spans;
    }

    @Override
    public void paint(Graphics2D g) {
        UsageLayout.antialias(g);
        int n = usage.periods().size();
        int right = leftWidth + n * column;
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, width() + 1, height() + 1);
        UsageLayout.text(g, UsageLayout.TITLE, UsageLayout.TEXT, caption, 8, TOP, TITLE_ROW);

        int headTop = TOP + TITLE_ROW;
        int bodyTop = headTop + 2 * ROW;
        int bottom = bodyTop + rows.size() * ROW;
        // header: left headers span both rows; periods have the month (or year) above the period label
        g.setColor(UsageLayout.HEADER);
        g.fillRect(0, headTop, right, 2 * ROW);
        int x = 0;
        for (int c = 0; c < headers.size(); c++) {
            UsageLayout.text(g, UsageLayout.BOLD, UsageLayout.TEXT, headers.get(c), x + PAD, headTop, 2 * ROW);
            x += leftWidths[c];
        }
        String lastGroup = null;
        for (int i = 0; i < n; i++) {
            String p = usage.periods().get(i);
            int cx = leftWidth + i * column;
            String group = UsageLayout.group(usage.by(), p);
            if (!group.equals(lastGroup)) {
                g.setColor(UsageLayout.GRID);
                g.drawLine(cx, headTop, cx, headTop + ROW);
                UsageLayout.text(g, UsageLayout.BOLD, UsageLayout.TEXT, group, cx + PAD, headTop, ROW);
                lastGroup = group;
            }
            UsageLayout.textCentred(g, UsageLayout.FONT, UsageLayout.TEXT, UsageLayout.label(usage.by(), p),
                    cx + column / 2, headTop + ROW, ROW);
        }
        // body
        for (int r = 0; r < rows.size(); r++) {
            Row row = rows.get(r);
            int top = bodyTop + r * ROW;
            if (row.owner()) {
                g.setColor(UsageLayout.OWNER_ROW);
                g.fillRect(0, top, right, ROW);
            }
            Font f = row.owner() ? UsageLayout.BOLD : UsageLayout.FONT;
            x = 0;
            UsageLayout.textRight(g, f, UsageLayout.TEXT, row.id(), x + leftWidths[0] - PAD, top, ROW);
            x += leftWidths[0];
            String name = fit(row.name(), f, leftWidths[1] - 2 * PAD - row.indent());
            UsageLayout.text(g, f, UsageLayout.TEXT, name, x + PAD + row.indent(), top, ROW);
            x += leftWidths[1];
            UsageLayout.textRight(g, f, UsageLayout.TEXT, row.total(), x + leftWidths[2] - PAD, top, ROW);
            x += leftWidths[2];
            if (resourceView) {
                UsageLayout.textRight(g, f, row.peakOver() ? UsageLayout.OVER : UsageLayout.TEXT, row.peak(),
                        x + leftWidths[3] - PAD, top, ROW);
            }
            for (int i = 0; i < n; i++) {
                int cx = leftWidth + i * column;
                boolean weekend = UsageLayout.weekend(usage.by(), usage.periods().get(i));
                if (row.over()[i]) {
                    g.setColor(UsageLayout.OVER_BACKGROUND);
                    g.fillRect(cx, top, column, ROW);
                } else if ((resourceView ? row.nonWorking()[i] : weekend) && !row.owner()) {
                    g.setColor(UsageLayout.NON_WORKING);
                    g.fillRect(cx, top, column, ROW);
                }
                double w = row.work().get(i);
                if (w != 0) {
                    UsageLayout.textRight(g, row.over()[i] ? UsageLayout.BOLD : f,
                            row.over()[i] ? UsageLayout.OVER : UsageLayout.TEXT, UsageLayout.hours(w),
                            cx + column - PAD, top, ROW);
                }
            }
        }
        // grid
        g.setColor(UsageLayout.GRID);
        for (int r = 0; r <= rows.size(); r++) {
            g.drawLine(0, bodyTop + r * ROW, right, bodyTop + r * ROW);
        }
        g.drawLine(leftWidth, headTop + ROW, right, headTop + ROW);
        x = 0;
        for (int c = 0; c < headers.size(); c++) {
            g.drawLine(x, headTop, x, bottom);
            x += leftWidths[c];
        }
        for (int i = 0; i <= n; i++) {
            int cx = leftWidth + i * column;
            g.drawLine(cx, headTop + ROW, cx, bottom);
        }
        g.setColor(UsageLayout.TEXT);
        g.drawRect(0, headTop, right, bottom - headTop);
        g.drawLine(leftWidth, headTop, leftWidth, bottom);
    }

    /** The text, cut with "…" if it is wider than {@code max}. */
    private static String fit(String s, Font f, int max) {
        if (UsageLayout.width(f, s) <= max) {
            return s;
        }
        String t = s;
        while (t.length() > 1 && UsageLayout.width(f, t + "…") > max) {
            t = t.substring(0, t.length() - 1);
        }
        return t + "…";
    }
}
