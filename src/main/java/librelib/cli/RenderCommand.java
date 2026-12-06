package librelib.cli;

import librelib.engine.EngineException;
import librelib.engine.PodSession;
import librelib.render.DiagramRenderer;
import librelib.render.RenderOptions;
import librelib.report.Period;
import librelib.spec.Syntax;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;

/** {@code librelib render FILE.pod --view gantt -o gantt.png}: report diagrams (docs/architecture.md §9). */
@Command(name = "render", mixinStandardHelpOptions = true,
        description = {"Draw a diagram of a .pod file with ProjectLibre's own print renderer, as PNG or SVG.",
                "Wide diagrams are split into pages with --width (OUT-1.png, OUT-2.png, …); the Gantt table",
                "is repeated on every page."})
final class RenderCommand implements Callable<Integer> {

    @Parameters(paramLabel = "FILE.pod", description = "ProjectLibre file to draw.")
    Path file;

    @Option(names = "--view", paramLabel = "VIEW", defaultValue = "gantt",
            description = {"gantt (default), tracking-gantt (Lab 5: current bars over the baseline, with % complete",
                    "and the baseline dates), network (PERT), wbs, rbs (resource breakdown) or",
                    "resource-sheet (the resource table, as in the GUI's Resource Sheet),",
                    "resource-chart (Lab 4 histogram: hours per period against what each resource can do),",
                    "resource-usage or task-usage (the GUI's usage views as a table of hours per period)."})
    String view;

    @Option(names = {"-o", "--output"}, paramLabel = "OUT", required = true,
            description = "Output file; .png or .svg decides the format.")
    Path output;

    @Option(names = "--columns", paramLabel = "LIST", split = ",",
            description = {"Gantt table columns, in order (the row number always comes first). Default:",
                    "name,duration,start,finish,predecessors (+resource_names if the file has resources).",
                    "Also: indicators, successors, wbs, notes, work, cost, percent_complete, total_slack,",
                    "free_slack, critical, actual_start, actual_finish, or a ProjectLibre id (Field.…).",
                    "resource-sheet: name,type,material_label,initials,group,max_units,standard_rate,",
                    "overtime_rate,cost_per_use,accrue_at,calendar (default); also email, work, cost, notes."})
    List<String> columns;

    @Option(names = "--from", paramLabel = "DATE",
            description = {"Gantt timeline start (2026-10-06 or 2026-10-06T08:00). Default: a day before the first task.",
                    "Usage views: the first day (default: the project start)."})
    String from;

    @Option(names = "--to", paramLabel = "DATE",
            description = {"Gantt timeline end. Default: three days after the last finish.",
                    "Usage views: the last day, included (default: the project finish)."})
    String to;

    @Option(names = "--scale", paramLabel = "SCALE", defaultValue = "days",
            description = "Gantt timescale: hours, days (default, as in the GUI), weeks, months or quarters.")
    String scale;

    @Option(names = "--zoom", paramLabel = "N", defaultValue = "0",
            description = "Network/WBS zoom step from -3 (smallest) to 2; 0 = the GUI's default.")
    int zoom;

    @Option(names = "--width", paramLabel = "PX", defaultValue = "0",
            description = {"Maximum page width in pixels at 96 dpi; wider diagrams become several pages.",
                    "0 (default) = one page. A4 landscape text width ≈ 950, portrait ≈ 620."})
    int width;

    @Option(names = "--dpi", paramLabel = "DPI", defaultValue = "96",
            description = "PNG resolution (default 96). 192 doubles the pixels at the same physical size.")
    int dpi;

    @Option(names = "--date-format", paramLabel = "PATTERN",
            description = "Dates in cells and boxes, as a Java SimpleDateFormat pattern, e.g. \"dd.MM.yy HH:mm\".")
    String dateFormat;

    @Option(names = "--box-width", paramLabel = "PX", defaultValue = "0",
            description = "Network/WBS box width (default: ProjectLibre's, PERT 200, WBS 170); wider boxes show"
                    + " longer names.")
    int boxWidth;

    @Option(names = "--by", paramLabel = "PERIOD",
            description = {"Usage views: day, week (Monday to Sunday) or month.",
                    "Default: day for up to 120 days, else week."})
    String by;

    @Option(names = "--resource", paramLabel = "REF", split = ",",
            description = {"resource-chart, resource-usage: only these resources (key, exact name or #row;",
                    "repeat or separate with commas). Default: every work resource (the chart: those with work)."})
    List<String> resources;

    @Spec
    CommandSpec spec;

    @Override
    public Integer call() throws IOException {
        PrintWriter err = spec.commandLine().getErr();
        RenderOptions options;
        try {
            options = new RenderOptions(RenderOptions.View.parse(view), columns == null ? List.of() : clean(columns),
                    date(from, "--from"), date(to, "--to"), RenderOptions.Scale.parse(scale),
                    zoom, width, dpi, dateFormat, boxWidth, by == null ? null : Period.parse(by),
                    resources == null ? List.of() : clean(resources));
        } catch (IllegalArgumentException e) {
            err.println("librelib render: " + e.getMessage());
            return ExitCodes.ENGINE;
        }
        if (CliSupport.engineMissing(spec)) {
            return ExitCodes.ENGINE;
        }
        DiagramRenderer.Result result;
        try {
            result = DiagramRenderer.render(PodSession.open(file), options, output);
        } catch (EngineException e) {
            err.println("librelib: " + e.getMessage());
            return ExitCodes.ENGINE;
        } catch (IllegalArgumentException e) {
            err.println("librelib render: " + e.getMessage());
            return ExitCodes.ENGINE;
        }
        PrintWriter out = spec.commandLine().getOut();
        int n = result.files().size();
        out.printf("Wrote %s: %s, %d page%s of %d × %d px (at 96 dpi)%n",
                n == 1 ? result.files().get(0) : result.files().get(0) + " … " + result.files().get(n - 1),
                options.view().cliName(), n, n == 1 ? "" : "s", result.pageWidth(), result.pageHeight());
        out.flush();
        return ExitCodes.OK;
    }

    private static List<String> clean(List<String> cols) {
        return cols.stream().flatMap(c -> Arrays.stream(c.split(","))).map(String::trim)
                .filter(c -> !c.isEmpty()).toList();
    }

    private static LocalDateTime date(String text, String option) {
        if (text == null) {
            return null;
        }
        try {
            return Syntax.dateTime(text, LocalTime.MIDNIGHT);
        } catch (Syntax.SyntaxException e) {
            throw new IllegalArgumentException(option + ": " + e.getMessage());
        }
    }
}
