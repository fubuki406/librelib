package librelib.cli;

import librelib.engine.EngineException;
import librelib.engine.Extractor;
import librelib.engine.PodSession;
import librelib.engine.UsageReader;
import librelib.report.Period;
import librelib.report.Json;
import librelib.report.Snapshot;
import librelib.report.SnapshotTables;
import librelib.report.TrackingTables;
import librelib.report.SnapshotTables.Style;
import librelib.report.Table;
import librelib.report.UsageTables;
import librelib.spec.Syntax;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;
import picocli.CommandLine.Model.CommandSpec;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

/** {@code librelib show FILE.pod}: what ProjectLibre computed, as tables, Markdown, JSON or CSV. */
@Command(name = "show", mixinStandardHelpOptions = true,
        description = {"Show what ProjectLibre computed for a .pod file.",
                "Without section options the project, statistics, tasks, resources, assignments and calendars"
                        + " are shown (CSV: tasks); --usage, --task-usage, --critical, --costs and --tracking only"
                        + " when asked for."})
final class ShowCommand implements Callable<Integer> {

    enum Format { table, md, json, csv }

    @Parameters(paramLabel = "FILE.pod", description = "ProjectLibre file to read.")
    Path file;

    @Option(names = "--project", description = "Project information and calendar options.")
    boolean project;

    @Option(names = {"--stats", "--statistics"}, description = "Project statistics (current, baseline, actual, remaining).")
    boolean stats;

    @Option(names = "--tasks", description = "Tasks with computed dates.")
    boolean tasks;

    @Option(names = "--resources", description = "The resource sheet: type, rates, max units, calendar, work and cost.")
    boolean resources;

    @Option(names = "--assignments", description = "Assignments: task, resource, units, work, cost, start, finish.")
    boolean assignments;

    @Option(names = {"--calendars", "--calendar"}, description = "Calendars in use: week and exceptions.")
    boolean calendars;

    @Option(names = "--critical", description = {"Critical path and slack: early/late dates, free and total slack,"
            + " critical flag; which tasks are critical, have slack or negative slack."})
    boolean critical;

    @Option(names = "--costs", description = {"Lab 5 cost table: % complete, cost, actual, remaining, baseline cost,"
            + " variance and work per task; summary rows and a project row with the sums."})
    boolean costs;

    @Option(names = "--tracking", description = {"Tracking: % complete, actual start and finish, baseline against current"
            + " dates with the variances, constraints and deadlines."})
    boolean tracking;

    @Option(names = "--usage", description = {"Resource Usage: hours per period for every work resource and its"
            + " assignments, its peak load, and the over-allocations (more work than max units × calendar)."})
    boolean usage;

    @Option(names = "--task-usage", description = "Task Usage: hours per period for every task and its resources.")
    boolean taskUsage;

    @Option(names = "--by", paramLabel = "PERIOD",
            description = "Usage periods: day, week (Monday to Sunday) or month. Default: day for up to 120 days, else week.")
    String by;

    @Option(names = "--from", paramLabel = "DATE", description = "First day of the usage table. Default: the project start.")
    String from;

    @Option(names = "--to", paramLabel = "DATE", description = "Last day of the usage table. Default: the project finish.")
    String to;

    @Option(names = {"-f", "--format"}, paramLabel = "FORMAT", defaultValue = "table",
            description = "table (default), md, json or csv.")
    Format format;

    @Option(names = {"-o", "--output"}, paramLabel = "FILE", description = "Write to FILE (UTF-8) instead of stdout.")
    Path output;

    @Spec
    CommandSpec spec;

    @Override
    public Integer call() throws IOException {
        int selected = (project ? 1 : 0) + (stats ? 1 : 0) + (tasks ? 1 : 0) + (resources ? 1 : 0)
                + (assignments ? 1 : 0) + (calendars ? 1 : 0) + (critical ? 1 : 0) + (usage ? 1 : 0)
                + (taskUsage ? 1 : 0) + (costs ? 1 : 0) + (tracking ? 1 : 0);
        if (format == Format.csv && selected > 1) {
            spec.commandLine().getErr().println("librelib show: CSV prints one section; choose one of"
                    + " --project, --stats, --tasks, --resources, --assignments, --calendars, --critical, --costs,"
                    + " --tracking, --usage, --task-usage");
            return ExitCodes.ENGINE;
        }
        UsageReader.Options usageOptions = null;
        if (usage || taskUsage) {
            try {
                usageOptions = new UsageReader.Options(by == null ? null : Period.parse(by), day(from, "--from"),
                        day(to, "--to"), taskUsage, usage);
            } catch (IllegalArgumentException e) {
                spec.commandLine().getErr().println("librelib show: " + e.getMessage());
                return ExitCodes.ENGINE;
            }
        } else if (by != null || from != null || to != null) {
            spec.commandLine().getErr().println("librelib show: --by, --from and --to go with --usage or --task-usage");
            return ExitCodes.ENGINE;
        }
        Extractor.Sections sections = selected == 0
                ? (format == Format.csv ? Extractor.Sections.NONE.withTasks() : Extractor.Sections.ALL)
                : new Extractor.Sections(project, stats, tasks || critical || costs || tracking, resources, assignments,
                        calendars);
        if (CliSupport.engineMissing(spec)) {
            return ExitCodes.ENGINE;
        }
        Snapshot snapshot;
        try {
            PodSession session = PodSession.open(file);
            snapshot = Extractor.snapshot(session, sections);
            if (usageOptions != null) {
                snapshot = snapshot.withUsage(UsageReader.read(session, usageOptions));
            }
        } catch (EngineException e) {
            spec.commandLine().getErr().println("librelib: " + e.getMessage());
            return ExitCodes.ENGINE;
        }
        CliSupport.write(spec, output, render(snapshot));
        return ExitCodes.OK;
    }

    private static LocalDate day(String text, String option) {
        if (text == null) {
            return null;
        }
        try {
            return Syntax.dateTime(text, java.time.LocalTime.MIDNIGHT).toLocalDate();
        } catch (Syntax.SyntaxException e) {
            throw new IllegalArgumentException(option + ": " + e.getMessage());
        }
    }

    private String render(Snapshot s) {
        if (format == Format.json) {
            return Json.write(s) + System.lineSeparator();
        }
        Style style = switch (format) {
            case md -> Style.MARKDOWN;
            case csv -> Style.CSV;
            default -> Style.TEXT;
        };
        List<Table> tables = new ArrayList<>();
        if (s.project() != null) {
            tables.add(SnapshotTables.project(s.project()));
        }
        if (s.statistics() != null) {
            tables.add(SnapshotTables.statistics(s.statistics()));
        }
        boolean onlyCritical = (critical || costs || tracking) && !tasks;
        if (s.tasks() != null && !onlyCritical) {
            tables.add(SnapshotTables.tasks(s.tasks(), style));
        }
        if (s.tasks() != null && critical) {
            tables.add(UsageTables.critical(s.tasks(), style));
            if (style != Style.CSV) {
                tables.add(UsageTables.criticalSummary(s.tasks()));
            }
        }
        if (s.tasks() != null && costs) {
            tables.add(TrackingTables.costs(s.tasks(), style));
        }
        if (s.tasks() != null && tracking) {
            tables.add(TrackingTables.tracking(s.tasks(), style));
        }
        // a file without resources gets no empty resource tables (JSON keeps the empty lists)
        if (s.resources() != null && (!s.resources().isEmpty() || style == Style.CSV)) {
            tables.add(SnapshotTables.resources(s.resources(), style));
        }
        if (s.assignments() != null && (!s.assignments().isEmpty() || style == Style.CSV)) {
            tables.add(SnapshotTables.assignments(s.assignments(), style));
        }
        if (s.calendars() != null) {
            tables.addAll(SnapshotTables.calendars(s.calendars(), style));
        }
        if (s.usage() != null) {
            if (usage) {
                tables.add(UsageTables.resourceUsage(s.usage(), style));
            }
            if (taskUsage && !(usage && style == Style.CSV)) {
                tables.add(UsageTables.taskUsage(s.usage(), style));
            }
            if (usage && style != Style.CSV) {
                tables.add(UsageTables.overallocations(s.usage(), style));
            }
        }
        StringBuilder sb = new StringBuilder();
        for (Table t : tables) {
            if (!sb.isEmpty()) {
                sb.append('\n');
            }
            sb.append(switch (style) {
                case MARKDOWN -> t.markdown();
                case CSV -> t.csv();
                case TEXT -> t.text();
            });
        }
        return sb.toString();
    }
}
