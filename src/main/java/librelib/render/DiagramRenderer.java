package librelib.render;

import com.projectlibre1.graphic.configuration.GraphicConfiguration;
import com.projectlibre1.options.EditOption;
import com.projectlibre1.pm.graphic.spreadsheet.renderer.FontManager;
import librelib.engine.PodSession;
import librelib.engine.UsageReader;
import librelib.report.Period;
import librelib.report.Usage;

import java.awt.Color;
import java.awt.Font;
import java.io.IOException;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.TimeZone;

/**
 * {@code librelib render}: draws a diagram of an open project and writes it as PNG or SVG pages.
 *
 * <p>ProjectLibre's print renderers paint Swing cell components whose text colour is unset ({@code null}); Swing
 * then draws the text in the Graphics' current colour. The GUI's print path happens to leave it black. Every paint
 * here therefore starts with a black Graphics, or the table cells come out empty (white on white). See
 * docs/decisions.md D33.
 */
public final class DiagramRenderer {

    /** What was written: one file per page. */
    public record Result(List<Path> files, int pageWidth, int pageHeight, int totalWidth) {}

    private DiagramRenderer() {}

    public static Result render(PodSession session, RenderOptions options, Path output) throws IOException {
        ImageOutput.Format format = ImageOutput.format(output);
        session.activate();
        session.recalculate();
        Font previousFont = FontManager.getOfflineDefaultFont();
        EditOption edit = EditOption.getInstance();
        SimpleDateFormat previousDates = edit.getDateFormat();
        GraphicConfiguration graphics = GraphicConfiguration.getInstance();
        int previousPert = graphics.getPertCellWidth();
        int previousTree = graphics.getTreeCellWidth();
        try {
            if (options.boxWidth() > 0) {
                // JVM-wide layout settings, read while laying out and painting: set for this render only.
                graphics.setPertCellWidth(options.boxWidth());
                graphics.setTreeCellWidth(options.boxWidth());
            }
            // The print path's font (GraphPageable): the Swing table font, Dialog 12 by default.
            FontManager.setOfflineDefaultFont(FontManager.DEFAULT_FONT != null
                    ? FontManager.DEFAULT_FONT : new Font(Font.DIALOG, Font.PLAIN, 12));
            if (options.dateFormat() != null) {
                edit.setDateFormat(dateFormat(options.dateFormat()));
            }
            if (options.view().isResourceView() && session.resourceCount() == 0) {
                throw new IllegalArgumentException("the " + options.view().cliName() + " view needs resources, and the file"
                        + " has none");
            }
            if (options.view().isUsage()) {
                return writeUsage(session, options, format, output);
            }
            if (options.view() == RenderOptions.View.tracking_gantt && !hasBaseline(session)) {
                throw new IllegalArgumentException("the tracking-gantt view draws the baseline, and the file has none;"
                        + " save one first (a change set with baseline: save)");
            }
            Diagram diagram = options.view().isNetwork()
                    ? new NetworkDiagram(session.project(), options)
                    : options.view() == RenderOptions.View.resource_sheet
                    ? GanttDiagram.resourceSheet(session.project(), options)
                    : new GanttDiagram(session.project(), options, session.resourceCount() > 0);
            return write(diagram, options, format, output);
        } finally {
            FontManager.setOfflineDefaultFont(previousFont);
            edit.setDateFormat(previousDates);
            graphics.setPertCellWidth(previousPert);
            graphics.setTreeCellWidth(previousTree);
        }
    }

    /**
     * The histogram or a usage table, from the timephased work ({@link UsageReader}, docs/decisions.md D53). Wide
     * ones are paged by periods: each page is a whole diagram for a slice of the periods, with its own title.
     */
    private static Result writeUsage(PodSession session, RenderOptions o, ImageOutput.Format format, Path output)
            throws IOException {
        Usage u = UsageReader.read(session, new UsageReader.Options(o.by(),
                o.from() == null ? null : o.from().toLocalDate(), o.to() == null ? null : o.to().toLocalDate(),
                o.view() == RenderOptions.View.task_usage, true));
        String name = session.project().getName();
        Map<Long, Double> scale = ResourceChart.maxima(u);
        Periodic whole = usageDiagram(o, u, name, scale, "");
        int n = u.periods().size();
        int perPage = n;
        if (o.maxWidth() > 0 && whole.width() + 1 > o.maxWidth()) {
            perPage = Math.max(1, (o.maxWidth() - 1 - whole.fixedWidth()) / whole.column());
        }
        int pageCount = (n + perPage - 1) / perPage;
        if (pageCount == 1) {
            return write(whole, o, format, output);
        }
        List<Path> files = new ArrayList<>();
        int maxWidth = 0;
        int maxHeight = 0;
        for (int p = 0; p < pageCount; p++) {
            Usage slice = u.window(p * perPage, Math.min(n, (p + 1) * perPage));
            Periodic d = usageDiagram(o, slice, name, scale, " (page " + (p + 1) + " of " + pageCount + ")");
            int w = d.width() + 1;
            int h = d.height() + 1;
            ImageOutput.Drawing drawing = ImageOutput.paint(format, w, h, o.dpi(), g -> {
                g.setColor(Color.BLACK);
                d.paint(g);
            });
            Path file = ImageOutput.pageFile(output, p + 1);
            ImageOutput.write(drawing, file);
            files.add(file);
            maxWidth = Math.max(maxWidth, w);
            maxHeight = Math.max(maxHeight, h);
        }
        return new Result(files, maxWidth, maxHeight, whole.width() + 1);
    }

    private static Periodic usageDiagram(RenderOptions o, Usage u, String name, Map<Long, Double> scale,
                                         String page) {
        String range = u.periods().get(0) + " … " + lastDay(u);
        return switch (o.view()) {
            case resource_chart -> new ResourceChart(u, o.resources(),
                    "Resource chart: " + name + ", " + UsageLayout.per(u.by()) + ", " + range + page, scale);
            case resource_usage -> UsageTable.resources(u, o.resources(),
                    "Resource usage: " + name + ", " + UsageLayout.per(u.by()) + ", " + range + page
                            + " (red: more work than the resource can do)");
            default -> UsageTable.tasks(u,
                    "Task usage: " + name + ", " + UsageLayout.per(u.by()) + ", " + range + page);
        };
    }

    /** The last day the usage covers: the day before the period after the last one. */
    /** True if a baseline is saved for any task (ProjectLibre's snapshot 0, "Baseline"). */
    private static boolean hasBaseline(PodSession session) {
        return session.tasks().stream().anyMatch(t -> t.getSnapshot(Integer.valueOf(0)) != null);
    }

    private static String lastDay(Usage u) {
        LocalDate last = LocalDate.parse(u.periods().get(u.periods().size() - 1));
        return Period.parse(u.by()).next(last).minusDays(1).toString();
    }

    static SimpleDateFormat dateFormat(String pattern) {
        SimpleDateFormat f;
        try {
            f = new SimpleDateFormat(pattern, Locale.US);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("bad date format \"" + pattern + "\": " + e.getMessage());
        }
        f.setTimeZone(TimeZone.getTimeZone("UTC")); // ProjectLibre's dates are wall clock in GMT millis
        return f;
    }

    private static Result write(Diagram d, RenderOptions o, ImageOutput.Format format, Path output)
            throws IOException {
        // +1: ProjectLibre draws the outer frame at x = width and y = height.
        int total = d.width() + 1;
        int height = d.height() + 1;
        List<Pages.Page> pages = Pages.split(total, d.fixedLeft(), o.maxWidth(), d.keepTogether());
        ImageOutput.Drawing drawing = ImageOutput.paint(format, total, height, o.dpi(), g -> {
            g.setColor(Color.BLACK);
            d.paint(g);
        });
        List<Path> files = new ArrayList<>();
        if (pages.size() == 1) {
            ImageOutput.write(drawing, output);
            return new Result(List.of(output), total, height, total);
        }
        int maxPageWidth = 0;
        for (int i = 0; i < pages.size(); i++) {
            Path file = ImageOutput.pageFile(output, i + 1);
            ImageOutput.writePage(drawing, pages.get(i), file);
            maxPageWidth = Math.max(maxPageWidth, pages.get(i).pageWidth() + 1);
            files.add(file);
        }
        return new Result(files, maxPageWidth, height, total);
    }
}
