package librelib.gui;

import librelib.engine.Extractor;
import librelib.report.Json;
import librelib.report.Snapshot;
import librelib.spec.Syntax;
import librelib.report.Usage;
import librelib.testing.EngineTest;
import librelib.testing.Gui;
import librelib.testing.GuiProbe;
import librelib.testing.NewJvm;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

/**
 * The GUI acceptance check, automated: every file librelib writes (and the course work file the GUI wrote) is opened
 * in the real ProjectLibre GUI, and what the GUI's task table shows must match {@code librelib show} cell by cell:
 * same rows in the same order, no blank rows in between, same names, durations, start and finish dates and
 * predecessors, same project calendar and calendar options; for files with resources, the same resource sheet,
 * resource names, work and costs (M4). Screenshots land in {@code build/gui-check/}.
 */
@EngineTest
@Tag("gui")
@EnabledIfSystemProperty(named = Gui.ENABLED_PROPERTY, matches = "true")
// On Windows, Java keeps ProjectLibre's preferences in the registry, so the GUI run would touch the host's ProjectLibre
// settings (recent files, run counter). Run it in the Linux container (docker/linux-test/README.md).
@DisabledOnOs(value = OS.WINDOWS, disabledReason = "run the GUI check in the Linux container")
class GuiMatchTest {

    @TempDir
    Path tmp;

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "lab1, examples/lab1.yaml",
            "saturday, examples/lab1_saturday_calendar.yaml",
            "options, src/test/resources/specs/options.yaml",
            "lab2, examples/lab2.yaml",
            "links, src/test/resources/specs/links.yaml",
            "link_types, src/test/resources/specs/link_types.yaml",
            "builtin, src/test/resources/specs/builtin.yaml",
            "lab3, examples/lab3.yaml",
            "resources, src/test/resources/specs/resources.yaml",
            "coursework, src/test/resources/pods/bsms_coursework.pod",
            // M5: files apply and dump made ("base + changes": build, then apply; "dump X": dump, then build)
            "lab2_applied, examples/lab1.yaml + examples/lab2_changes.yaml",
            "lab3_applied, examples/lab2.yaml + examples/lab3_changes.yaml",
            "edits, examples/lab3.yaml + src/test/resources/changes/edits.yaml",
            "coursework_edits, src/test/resources/pods/bsms_coursework.pod + src/test/resources/changes/coursework_edits.yaml",
            "coursework_dumped, dump src/test/resources/pods/bsms_coursework.pod",
            // M6: the Lab 4 over-allocation, its two fixes, and the course work before its second engineer
            "lab4, examples/lab3.yaml + examples/lab4_changes.yaml",
            "lab4_fix_delay, examples/lab3.yaml + examples/lab4_changes.yaml + examples/lab4_fix_delay_changes.yaml",
            "coursework_conflict, src/test/resources/pods/bsms_coursework.pod + src/test/resources/changes/coursework_conflict.yaml",
            // M7: Lab 5 (baseline, progress, the course work's longer task, a real pause), constraints, build steps
            "lab5, examples/lab3.yaml + examples/lab5_changes.yaml",
            "lab5_pause, examples/lab3.yaml + examples/lab5_pause_changes.yaml",
            "constraints, src/test/resources/specs/constraints.yaml",
            "tracking_steps, src/test/resources/specs/tracking_steps.yaml"})
    void guiShowsWhatLibrelibShows(String name, String source) throws Exception {
        Path pod = make(name, source);
        Snapshot cli = NewJvm.reopen(pod);
        GuiProbe.Result gui = Gui.open(pod, "gui-" + name);
        // librelib's diagrams of the same file, next to the GUI's screenshots (gui-<name>.png, .network.png, .wbs.png)
        List<String> views = new ArrayList<>(List.of("gantt", "network", "wbs"));
        if (!cli.resources().isEmpty()) {
            views.addAll(List.of("resource-sheet", "rbs")); // next to gui-<name>.resources.png, .rbs.png
            // M6: next to gui-<name>.resource-usage.png, .histogram.png, .task-usage.png
            views.addAll(List.of("resource-usage", "resource-chart", "task-usage"));
        }
        boolean baseline = cli.tasks().stream().anyMatch(t -> t.baseline() != null);
        if (baseline) {
            views.add("tracking-gantt"); // M7: next to gui-<name>.tracking-gantt.png
        }
        for (String view : views) {
            Path img = Path.of("build/gui-check", "gui-" + name + ".librelib-" + view + ".png");
            NewJvm.Result r = NewJvm.librelib("render", pod.toString(), "--view", view, "-o", img.toString());
            assertThat(r.exitCode()).as(view + ": " + r.stderr()).isZero();
        }

        assertThat(gui.error()).as("GUI probe error").isNull();
        assertThat(gui.dialogs()).as("dialogs the GUI opened (errors, recovery prompts)").isEmpty();
        assertThat(gui.headers()).contains("Name", "Duration", "Start", "Finish", "Predecessors");
        assertThat(gui.blankRowsBeforeLastTask()).as("blank rows between tasks (hidden-rows bug)").isZero();
        assertThat(gui.rows()).as("task rows in the GUI").hasSameSizeAs(cli.tasks());

        assertResourcesMatch(cli, gui);
        assertTrackingMatches(cli, gui, baseline);
        assertUsageMatches(pod, cli, gui);
        assertSoftly(soft -> {
            soft.assertThat(gui.title()).as("window title").contains(cli.project().name());
            soft.assertThat(gui.calendar()).as("project calendar").isEqualTo(cli.project().calendar());
            soft.assertThat(gui.hoursPerDay()).as("hours per day").isEqualTo(cli.project().hoursPerDay());
            soft.assertThat(gui.hoursPerWeek()).as("hours per week").isEqualTo(cli.project().hoursPerWeek());
            soft.assertThat(gui.daysPerMonth()).as("days per month").isEqualTo(cli.project().daysPerMonth());
            for (int i = 0; i < cli.tasks().size(); i++) {
                Snapshot.TaskRow t = cli.tasks().get(i);
                Map<String, String> g = gui.rows().get(i);
                String row = "row " + (i + 1) + " (" + t.name() + ") ";
                soft.assertThat(g.get("Name")).as(row + "name").isEqualTo(t.name());
                soft.assertThat(g.get("Duration")).as(row + "duration").isEqualTo(t.duration());
                soft.assertThat(Gui.date(g.get("Start"))).as(row + "start").isEqualTo(t.start());
                soft.assertThat(Gui.date(g.get("Finish"))).as(row + "finish").isEqualTo(t.finish());
                soft.assertThat(g.get("Predecessors")).as(row + "predecessors").isEqualTo(nz(t.predecessors()));
                if (g.containsKey("Resource Names")) {
                    soft.assertThat(g.get("Resource Names")).as(row + "resource names").isEqualTo(nz(t.resourceNames()));
                }
            }
        });
    }

    /** The file to check: a .pod as is, a built spec, either with a change set applied, or a dump rebuilt. */
    private Path make(String name, String source) throws Exception {
        if (source.startsWith("dump ")) {
            Path spec = tmp.resolve(name + ".yaml");
            NewJvm.Result d = NewJvm.librelib("dump", source.substring(5).strip(), "-o", spec.toString());
            assertThat(d.exitCode()).as(d.stderr()).isZero();
            return make(name, spec.toString());
        }
        if (source.contains(" + ")) {
            int last = source.lastIndexOf(" + "); // "a + b + c": (a + b), then c
            Path base = make(name + "_base", source.substring(0, last).strip());
            Path pod = tmp.resolve(name + ".pod");
            NewJvm.Result a = NewJvm.librelib("apply", base.toString(), source.substring(last + 3).strip(), "-o",
                    pod.toString());
            assertThat(a.exitCode()).as(a.stderr()).isZero();
            return pod;
        }
        if (source.endsWith(".pod")) {
            return Path.of(source);
        }
        Path pod = tmp.resolve(name + ".pod");
        NewJvm.Result b = NewJvm.librelib("build", source, "-o", pod.toString());
        assertThat(b.exitCode()).as(b.stderr()).isZero();
        return pod;
    }

    /**
     * The resource sheet and the costs: the GUI's Resources view shows the same resources with the same fields, and
     * the project the GUI loaded has the same work and cost per task and per resource, with every resource on the
     * calendar librelib reports (same name, same exceptions: D40).
     */
    private static void assertResourcesMatch(Snapshot cli, GuiProbe.Result gui) {
        assertThat(gui.taskModel()).as("tasks in the GUI's project").hasSameSizeAs(cli.tasks());
        assertThat(gui.resourceModel()).as("resources in the GUI's project").hasSameSizeAs(cli.resources());
        if (cli.resources().isEmpty()) {
            return;
        }
        assertThat(gui.resourceHeaders()).as("GUI resource sheet headers").contains("Name");
        assertThat(gui.resources()).as("rows of the GUI's resource sheet").hasSameSizeAs(cli.resources());
        assertSoftly(soft -> {
            for (int i = 0; i < cli.tasks().size(); i++) {
                Snapshot.TaskRow t = cli.tasks().get(i);
                Map<String, String> m = gui.taskModel().get(i);
                String row = "task row " + (i + 1) + " (" + t.name() + ") ";
                soft.assertThat(money(m.get("cost"))).as(row + "cost").isEqualTo(cents(t.cost()));
                soft.assertThat(m.get("work")).as(row + "work").isEqualTo(t.work());
                soft.assertThat(m.get("resourceNames")).as(row + "resource names").isEqualTo(nz(t.resourceNames()));
            }
            for (int i = 0; i < cli.resources().size(); i++) {
                Snapshot.ResourceRow r = cli.resources().get(i);
                Map<String, String> g = gui.resources().get(i);
                Map<String, String> m = gui.resourceModel().get(i);
                String row = "resource row " + (i + 1) + " (" + r.name() + ") ";
                boolean work = r.type().equals("work");
                soft.assertThat(g.get("Name")).as(row + "name").isEqualTo(r.name());
                cell(soft, g, row + "type", r.type(), s -> s.toLowerCase(Locale.ROOT), "Type");
                cell(soft, g, row + "initials", nz(r.initials()), s -> s, "Initials");
                cell(soft, g, row + "group", nz(r.group()), s -> s, "Group");
                cell(soft, g, row + "material label", nz(r.materialLabel()), s -> s, "Material Label");
                cell(soft, g, row + "e-mail", nz(r.email()), s -> s, "E-mail Address");
                cell(soft, g, row + "standard rate", r.standardRate(), Extractor::rate, "Standard Rate", "Std. Rate");
                cell(soft, g, row + "cost per use", String.valueOf(r.costPerUse()), s -> String.valueOf(money(s)),
                        "Cost Per Use", "Cost/Use");
                cell(soft, g, row + "accrue at", r.accrueAt(), s -> s.toLowerCase(Locale.ROOT), "Accrue At");
                if (work) {
                    cell(soft, g, row + "max units", r.maxUnits(), s -> s, "Max. Units", "Max Units");
                    cell(soft, g, row + "overtime rate", r.overtimeRate(), Extractor::rate, "Overtime Rate",
                            "Ovt. Rate");
                    cell(soft, g, row + "base calendar", r.calendar(), s -> s, "Base Calendar");
                    soft.assertThat(m.get("calendar")).as(row + "calendar in the GUI's project").isEqualTo(r.calendar());
                    soft.assertThat(m.get("calendarExceptions")).as(row + "exceptions of its calendar in the GUI")
                            .isEqualTo(String.valueOf(exceptionsOf(cli, r)));
                }
                soft.assertThat(m.get("work")).as(row + "work").isEqualTo(r.work());
                soft.assertThat(money(m.get("cost"))).as(row + "cost").isEqualTo(cents(r.cost()));
            }
        });
    }

    /**
     * M7: the project the GUI loaded has the same progress, baseline, constraints and deadlines as librelib reads, and
     * the GUI's Tracking Gantt shows the same % complete in every row.
     */
    private static void assertTrackingMatches(Snapshot cli, GuiProbe.Result gui, boolean baseline) {
        assertThat(gui.taskModel()).as("tasks in the GUI's project").hasSameSizeAs(cli.tasks());
        if (baseline) {
            assertThat(gui.tracking()).as("rows of the GUI's Tracking Gantt (headers " + gui.trackingHeaders() + ")")
                    .hasSameSizeAs(cli.tasks());
        }
        String percentHeader = gui.trackingHeaders() == null ? null : gui.trackingHeaders().stream()
                .filter(h -> h.contains("Complete") && !h.contains("Physical")).findFirst().orElse(null);
        assertSoftly(soft -> {
            for (int i = 0; i < cli.tasks().size(); i++) {
                Snapshot.TaskRow t = cli.tasks().get(i);
                Map<String, String> m = gui.taskModel().get(i);
                String row = "task row " + (i + 1) + " (" + t.name() + ") ";
                String percent = t.progress() == null ? "0%" : t.progress().percentComplete();
                soft.assertThat(m.get("percentComplete")).as(row + "% complete").isEqualTo(percent);
                soft.assertThat(m.get("hasBaseline")).as(row + "has a baseline")
                        .isEqualTo(String.valueOf(t.baseline() != null));
                if (t.baseline() != null) {
                    soft.assertThat(Gui.date(m.get("baselineStart"))).as(row + "baseline start")
                            .isEqualTo(t.baseline().start());
                    soft.assertThat(Gui.date(m.get("baselineFinish"))).as(row + "baseline finish")
                            .isEqualTo(t.baseline().finish());
                }
                if (!t.summary()) {
                    if (t.baseline() != null) {
                        soft.assertThat(money(m.get("baselineCost"))).as(row + "baseline cost")
                                .isEqualTo(cents(t.baseline().cost()));
                    }
                    if (t.progress() != null) {
                        soft.assertThat(money(m.get("actualCost"))).as(row + "actual cost")
                                .isEqualTo(cents(t.progress().actualCost()));
                        soft.assertThat(money(m.get("remainingCost"))).as(row + "remaining cost")
                                .isEqualTo(cents(t.progress().remainingCost()));
                        if (t.progress().actualStart() != null) {
                            soft.assertThat(Gui.date(m.get("actualStart"))).as(row + "actual start")
                                    .isEqualTo(t.progress().actualStart());
                        }
                    }
                    String type = t.constraint() == null ? "asap" : t.constraint();
                    soft.assertThat(m.get("constraintType")).as(row + "constraint type")
                            .isEqualTo(Syntax.CONSTRAINT_NAMES.get(Syntax.CONSTRAINT_TYPES.indexOf(type)));
                    if (t.constraintDate() != null) {
                        soft.assertThat(Gui.date(m.get("constraintDate"))).as(row + "constraint date")
                                .isEqualTo(t.constraintDate());
                    }
                }
                if (t.deadline() != null) {
                    soft.assertThat(Gui.date(m.get("deadline"))).as(row + "deadline").isEqualTo(t.deadline());
                }
                if (baseline && percentHeader != null && i < gui.tracking().size()) {
                    soft.assertThat(gui.tracking().get(i).get("Name")).as(row + "Tracking Gantt name")
                            .isEqualTo(t.name());
                    soft.assertThat(gui.tracking().get(i).get(percentHeader)).as(row + "Tracking Gantt % complete")
                            .isEqualTo(percent);
                }
            }
        });
    }

    /**
     * M6 (D53): the GUI's Resource Usage and Task Usage views show, day by day, the hours librelib reads. Every work
     * resource and every task is compared with its assignments: the Work column, and the hours of every day of the
     * GUI's time grid (a blank or {@code 0h} cell is 0). Material resources are left out (no timephased work, D51).
     */
    private static void assertUsageMatches(Path pod, Snapshot cli, GuiProbe.Result gui) throws Exception {
        if (cli.resources().isEmpty()) {
            return;
        }
        assertThat(gui.resourceUsage()).as("rows of the GUI's Resource Usage view").isNotEmpty();
        assertThat(gui.taskUsage()).as("rows of the GUI's Task Usage view").isNotEmpty();
        TreeSet<String> days = new TreeSet<>();
        for (List<GuiProbe.UsageRow> view : List.of(gui.resourceUsage(), gui.taskUsage())) {
            for (GuiProbe.UsageRow row : view) {
                days.addAll(row.hours().keySet());
            }
        }
        assertThat(days).as("GUI time grid columns start at midnight (days)").allMatch(d -> d.endsWith("T00:00"));
        NewJvm.Result r = NewJvm.librelib("show", pod.toString(), "--usage", "--task-usage", "--by", "day", "--from",
                days.first().substring(0, 10), "--to", days.last().substring(0, 10), "-f", "json");
        assertThat(r.exitCode()).as(r.stderr()).isZero();
        Usage u = Json.readSnapshot(r.stdout()).usage();
        List<String> material = cli.resources().stream().filter(x -> x.type().equals("material"))
                .map(Snapshot.ResourceRow::name).toList();
        assertSoftly(soft -> {
            // Resource Usage: a resource row, then its assignment rows (one per task, in the GUI's own order)
            List<String> seen = new ArrayList<>();
            Usage.ResourceUsage current = null;
            boolean skip = false;
            for (GuiProbe.UsageRow row : gui.resourceUsage()) {
                String name = row.cells().get("Name");
                Usage.ResourceUsage resource = u.resources().stream().filter(x -> x.name().equals(name)).findFirst()
                        .orElse(null);
                if (resource != null || material.contains(name)) {
                    current = resource;
                    skip = resource == null;
                    if (resource != null) {
                        seen.add(name);
                        soft.assertThat(number(row.cells().get("Work"))).as("resource usage: " + name + " work")
                                .isEqualTo(resource.total());
                        series(soft, "resource usage: " + name, u, row, resource.work());
                    }
                    continue;
                }
                if (skip) {
                    continue;
                }
                String owner = current == null ? "?" : current.name();
                Usage.Line line = current == null ? null : current.assignments().stream()
                        .filter(a -> a.name().equals(name)).findFirst().orElse(null);
                soft.assertThat(line).as("resource usage: " + owner + " → task " + name + " in librelib").isNotNull();
                if (line != null) {
                    series(soft, "resource usage: " + owner + " → " + name, u, row, line.work());
                }
            }
            soft.assertThat(seen).as("work resources in the GUI's Resource Usage view")
                    .containsExactlyElementsOf(u.resources().stream().map(Usage.ResourceUsage::name).toList());

            // Task Usage: the task rows in outline order, each followed by its assignment rows
            int next = 0;
            Usage.TaskUsage task = null;
            for (GuiProbe.UsageRow row : gui.taskUsage()) {
                String name = row.cells().get("Name");
                if (next < u.tasks().size() && u.tasks().get(next).name().equals(name)) {
                    task = u.tasks().get(next++);
                    soft.assertThat(number(row.cells().get("Work"))).as("task usage: " + name + " work")
                            .isEqualTo(task.total());
                    series(soft, "task usage: " + name, u, row, task.work());
                    continue;
                }
                if (material.contains(name) || task == null) {
                    continue;
                }
                Usage.TaskUsage owner = task;
                Usage.Line line = owner.assignments().stream().filter(a -> a.name().equals(name)).findFirst()
                        .orElse(null);
                soft.assertThat(line).as("task usage: " + owner.name() + " → resource " + name + " in librelib")
                        .isNotNull();
                if (line != null) {
                    series(soft, "task usage: " + owner.name() + " → " + name, u, row, line.work());
                }
            }
            soft.assertThat(next).as("tasks in the GUI's Task Usage view").isEqualTo(u.tasks().size());
        });
    }

    /** Every day of librelib's series against the GUI's cell of that day (missing or blank = 0). */
    private static void series(SoftAssertions soft, String what, Usage u, GuiProbe.UsageRow row, List<Double> hours) {
        for (int i = 0; i < u.periods().size(); i++) {
            String cell = row.hours().get(u.periods().get(i) + "T00:00");
            Double gui = number(cell);
            soft.assertThat(gui == null ? 0 : gui).as(what + " on " + u.periods().get(i) + " (GUI: " + cell + ")")
                    .isCloseTo(hours.get(i), org.assertj.core.data.Offset.offset(0.01));
        }
    }

    /** {@code 222 hours}, {@code 16h} → 222.0, 16.0; null for blank. */
    private static Double number(String gui) {
        if (gui == null || gui.isBlank()) {
            return null;
        }
        String digits = gui.replaceAll("[^0-9.-]", "");
        return digits.isEmpty() ? null : Double.valueOf(digits);
    }

    /** Compares a GUI cell (under the first of {@code headers} the GUI shows) with librelib's value. */
    private static void cell(SoftAssertions soft, Map<String, String> g, String what, String expected,
                             Function<String, String> normalize, String... headers) {
        for (String h : headers) {
            if (g.containsKey(h)) {
                soft.assertThat(normalize.apply(g.get(h))).as(what + " (GUI: " + g.get(h) + ")").isEqualTo(expected);
                return;
            }
        }
    }

    private static int exceptionsOf(Snapshot cli, Snapshot.ResourceRow r) {
        return cli.calendars().stream().filter(c -> c.name().equals(r.calendar())
                        && c.usedBy().contains("resource " + r.name()))
                .findFirst().map(c -> c.exceptions().size()).orElse(-1);
    }

    /** librelib's exact value as the GUI shows it, to the cent ($219,160.87 for 219160.8695…). */
    private static Double cents(Double v) {
        return v == null ? null : Math.round(v * 100) / 100.0;
    }

    /** {@code $16,480.00} → 16480.0 */
    private static Double money(String gui) {
        if (gui == null || gui.isBlank()) {
            return null;
        }
        return Double.valueOf(gui.replaceAll("[^0-9.-]", ""));
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
