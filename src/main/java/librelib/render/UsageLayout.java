package librelib.render;

import librelib.report.Usage;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * What the usage views ({@code resource-chart}, {@code resource-usage}, {@code task-usage}) share: fonts, colours,
 * period labels and the choice of resources. Pure Java2D, no ProjectLibre (docs/decisions.md D53).
 */
final class UsageLayout {

    /** ProjectLibre's print font (D33): Dialog 12, which has Cyrillic glyphs where DejaVu is installed. */
    static final Font FONT = new Font(Font.DIALOG, Font.PLAIN, 12);
    static final Font BOLD = FONT.deriveFont(Font.BOLD);
    static final Font TITLE = new Font(Font.DIALOG, Font.BOLD, 13);
    static final Font SMALL = new Font(Font.DIALOG, Font.PLAIN, 11);

    static final Color TEXT = Color.BLACK;
    static final Color GRID = new Color(0xC8C8C8);
    static final Color HEADER = new Color(0xE4E4E4);
    static final Color OWNER_ROW = new Color(0xF0F0F0);
    /** Work within what the resource can do: ProjectLibre's non-critical blue. */
    static final Color WORK = new Color(0x4F7FCF);
    /** Work above what the resource can do. */
    static final Color OVER = new Color(0xE02020);
    static final Color OVER_BACKGROUND = new Color(0xFDE0E0);
    static final Color AVAILABLE = new Color(0x1E8C3A);
    static final Color NON_WORKING = new Color(0xEDEDED);

    /** Font metrics without a screen. */
    private static final Graphics2D MEASURE;

    static {
        BufferedImage img = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        MEASURE = img.createGraphics();
        MEASURE.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        MEASURE.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
    }

    private UsageLayout() {}

    static int width(Font f, String text) {
        FontMetrics m = MEASURE.getFontMetrics(f);
        return (int) Math.ceil(m.getStringBounds(text, MEASURE).getWidth());
    }

    static void antialias(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
    }

    /** Text with its baseline placed so that it is vertically centred in a row starting at {@code top}. */
    static void text(Graphics2D g, Font f, Color c, String s, int x, int top, int rowHeight) {
        g.setFont(f);
        g.setColor(c);
        FontMetrics m = g.getFontMetrics();
        g.drawString(s, x, top + (rowHeight - m.getHeight()) / 2 + m.getAscent());
    }

    static void textRight(Graphics2D g, Font f, Color c, String s, int right, int top, int rowHeight) {
        text(g, f, c, s, right - width(f, s), top, rowHeight);
    }

    static void textCentred(Graphics2D g, Font f, Color c, String s, int centre, int top, int rowHeight) {
        text(g, f, c, s, centre - width(f, s) / 2, top, rowHeight);
    }

    /** The lower header label of a period: {@code 06} (day), {@code 05.10} (week from Monday), {@code 10} (month). */
    static String label(String by, String period) {
        LocalDate d = LocalDate.parse(period);
        return switch (by) {
            case "day" -> two(d.getDayOfMonth());
            case "week" -> two(d.getDayOfMonth()) + "." + two(d.getMonthValue());
            default -> two(d.getMonthValue());
        };
    }

    /** The upper header label: the month ({@code 10.2026}) for days and weeks, the year for months. */
    static String group(String by, String period) {
        LocalDate d = LocalDate.parse(period);
        return "month".equals(by) ? String.valueOf(d.getYear()) : two(d.getMonthValue()) + "." + d.getYear();
    }

    /** True for Saturdays and Sundays of a by-day table (shaded as in ProjectLibre's usage views). */
    static boolean weekend(String by, String period) {
        if (!"day".equals(by)) {
            return false;
        }
        DayOfWeek w = LocalDate.parse(period).getDayOfWeek();
        return w == DayOfWeek.SATURDAY || w == DayOfWeek.SUNDAY;
    }

    /** {@code by} in the singular for titles: {@code hours per day}. */
    static String per(String by) {
        return "hours per " + by + ("week".equals(by) ? " (Monday to Sunday)" : "");
    }

    /**
     * The work resources to draw. {@code refs} are keys, exact names or {@code #row}; empty = all of them
     * ({@code withWorkOnly}: only those with work in the range).
     */
    static List<Usage.ResourceUsage> select(Usage u, List<String> refs, boolean withWorkOnly) {
        if (refs.isEmpty()) {
            return u.resources().stream().filter(r -> !withWorkOnly || r.total() > 0).toList();
        }
        Set<Usage.ResourceUsage> result = new LinkedHashSet<>();
        for (String ref : refs) {
            result.add(find(u.resources(), ref.strip()));
        }
        return List.copyOf(result);
    }

    private static Usage.ResourceUsage find(List<Usage.ResourceUsage> resources, String ref) {
        for (Usage.ResourceUsage r : resources) {
            if (ref.equals(r.key())) {
                return r;
            }
        }
        if (ref.startsWith("#")) {
            for (Usage.ResourceUsage r : resources) {
                if (ref.equals("#" + r.id())) {
                    return r;
                }
            }
        }
        List<Usage.ResourceUsage> byName = resources.stream().filter(r -> ref.equals(r.name())).toList();
        if (byName.size() == 1) {
            return byName.get(0);
        }
        List<String> names = new ArrayList<>();
        for (Usage.ResourceUsage r : resources) {
            names.add("#" + r.id() + " " + r.name());
        }
        throw new IllegalArgumentException((byName.isEmpty() ? "no work resource \"" : "more than one resource named \"")
                + ref + "\" (refs: key, exact name or #row; material resources have no timephased work);"
                + " work resources: " + String.join(", ", names));
    }

    /** Titles and legends wrap at this width at least, so that a narrow page still has readable lines. */
    static final int MIN_WRAP = 480;

    /** Splits {@code text} at spaces into lines no wider than {@code width} (a longer word gets its own line). */
    static List<String> wrap(Font f, String text, int width) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            String candidate = line.isEmpty() ? word : line + " " + word;
            if (!line.isEmpty() && width(f, candidate) > width) {
                lines.add(line.toString());
                line = new StringBuilder(word);
            } else {
                line = new StringBuilder(candidate);
            }
        }
        if (!line.isEmpty()) {
            lines.add(line.toString());
        }
        return lines;
    }

    /** Hours as a cell or axis label: {@code 16}, {@code 2.5}. */
    static String hours(double h) {
        double r = Math.round(h * 100) / 100.0;
        return r == Math.rint(r) ? String.valueOf((long) r) : String.valueOf(r);
    }

    private static String two(int n) {
        return n < 10 ? "0" + n : String.valueOf(n);
    }
}
