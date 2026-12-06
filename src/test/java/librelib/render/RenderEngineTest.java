package librelib.render;

import librelib.engine.Builder;
import librelib.engine.PodSession;
import librelib.report.Period;
import librelib.render.RenderOptions.View;
import librelib.spec.SpecIO;
import librelib.testing.EngineTest;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Element;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.stream.ImageInputStream;
import javax.xml.parsers.DocumentBuilderFactory;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Renders the lab examples and the course work file. Text checks use SVG (its text is searchable); pixel checks
 * use PNG. The images are also copied to build/render-check/ for a look.
 */
@EngineTest
class RenderEngineTest {

    static final Path COURSEWORK = Path.of("src/test/resources/pods/bsms_coursework.pod");
    static final Path CHECK_DIR = Path.of("build/render-check");

    @TempDir
    static Path tmp;
    static Path lab1;
    static Path lab2;
    static Path lab3;

    @BeforeAll
    static void buildExamples() throws Exception {
        lab1 = Builder.build(SpecIO.read(Path.of("examples/lab1.yaml"))).save(tmp.resolve("lab1.pod"), false);
        lab2 = Builder.build(SpecIO.read(Path.of("examples/lab2.yaml"))).save(tmp.resolve("lab2.pod"), false);
        lab3 = Builder.build(SpecIO.read(Path.of("examples/lab3.yaml"))).save(tmp.resolve("lab3.pod"), false);
        Files.createDirectories(CHECK_DIR);
    }

    private static DiagramRenderer.Result render(Path pod, RenderOptions o, String name) throws Exception {
        Path out = tmp.resolve(name);
        DiagramRenderer.Result r = DiagramRenderer.render(PodSession.open(pod), o, out);
        for (Path f : r.files()) {
            Files.copy(f, CHECK_DIR.resolve(f.getFileName()), StandardCopyOption.REPLACE_EXISTING);
        }
        return r;
    }

    private static String svg(Path pod, RenderOptions o, String name) throws Exception {
        DiagramRenderer.Result r = render(pod, o, name);
        assertThat(r.files()).hasSize(1);
        String text = Files.readString(r.files().get(0), StandardCharsets.UTF_8);
        assertWellFormed(text);
        // JDK 20+ (CLDR) writes a narrow no-break space before AM/PM, as the GUI on its bundled JDK 21 does
        return text.replace(' ', ' ');
    }

    private static void assertWellFormed(String svg) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        // JFreeSVG writes a DOCTYPE; never fetch its DTD from w3.org (offline runs, HTTP 429 under load)
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        Element root = factory.newDocumentBuilder()
                .parse(new java.io.ByteArrayInputStream(svg.getBytes(StandardCharsets.UTF_8))).getDocumentElement();
        assertThat(root.getTagName()).isEqualTo("svg");
    }

    @Test
    void ganttTableCellsAreFilled() throws Exception {
        String s = svg(lab2, RenderOptions.of(View.gantt), "lab2_gantt.svg");
        // the spike's bug: headers drawn, cells empty (text painted white on white)
        assertThat(s).contains(">Name<", ">Duration<", ">Predecessors<",
                ">Збір і аналіз вимог до BSMS<", ">Визначення контрольних параметрів і порогів<", // not cut off
                ">4.75 days<", ">10/12/26, 8:00 AM<", ">4FS-1 day<", ">9SS+2 days<", ">14FF<", ">12.75 days<");
        assertThat(s).doesNotContain("fill: rgb(255,255,255); fill-opacity: 1.0; font-family");
        assertThat(s).doesNotContain(">Resource Names<"); // no resources in the labs
        assertThat(s).contains(">4 Oct 26<"); // the first week label is not cut off
    }

    @Test
    void ganttPngShowsCriticalAndNonCriticalBars() throws Exception {
        DiagramRenderer.Result r = render(lab2, RenderOptions.of(View.gantt), "lab2_gantt.png");
        BufferedImage img = ImageIO.read(r.files().get(0).toFile());
        assertThat(img.getWidth()).isEqualTo(r.totalWidth());
        assertThat(img.getWidth()).isBetween(1500, 2500); // trimmed to the project, not +30 days
        int red = 0;
        int blue = 0;
        int dark = 0;
        int tableWidth = 650;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                int rgb = img.getRGB(x, y);
                int cr = (rgb >> 16) & 0xFF;
                int cg = (rgb >> 8) & 0xFF;
                int cb = rgb & 0xFF;
                if (cr > 200 && cg < 180 && cb < 180) {
                    red++;
                } else if (cb > 200 && cr < 180 && cg < 180) {
                    blue++;
                }
                if (x > 50 && x < tableWidth && y > 40 && cr < 80 && cg < 80 && cb < 80) {
                    dark++;
                }
            }
        }
        assertThat(red).as("critical bars").isGreaterThan(2000);
        assertThat(blue).as("the one non-critical bar (row 10)").isGreaterThan(300);
        assertThat(dark).as("text in the table").isGreaterThan(3000);
    }

    @Test
    void lab1GanttHasAllRows() throws Exception {
        String s = svg(lab1, RenderOptions.of(View.gantt), "lab1_gantt.svg");
        assertThat(s).contains(">Розгортання восьми контрольних точок<", ">10/21/26, 9:00 AM<", ">19<");
    }

    @Test
    void wideGanttIsSplitIntoPagesWithTheTableOnEach() throws Exception {
        DiagramRenderer.Result r = render(lab2, RenderOptions.of(View.gantt).withMaxWidth(950), "lab2_paged.svg");
        assertThat(r.files()).hasSizeGreaterThan(2);
        assertThat(r.files().get(0).getFileName().toString()).isEqualTo("lab2_paged-1.svg");
        for (Path f : r.files()) {
            String page = Files.readString(f, StandardCharsets.UTF_8);
            assertWellFormed(page);
            assertThat(page).contains(">Збір і аналіз вимог до BSMS<");
            int width = Integer.parseInt(page.replaceFirst("(?s).*?<svg [^>]*width=\"(\\d+)\".*", "$1"));
            assertThat(width).isLessThanOrEqualTo(950);
        }
        DiagramRenderer.Result png = render(lab2, RenderOptions.of(View.gantt).withMaxWidth(950).withDpi(192),
                "lab2_paged.png");
        assertThat(png.files()).hasSameSizeAs(r.files());
        BufferedImage first = ImageIO.read(png.files().get(0).toFile());
        assertThat(first.getWidth()).isLessThanOrEqualTo(2 * 950).isGreaterThan(2 * 900);
        assertThat(dpiOf(png.files().get(0))).isEqualTo(192);
    }

    @Test
    void optionsChangeColumnsWindowScaleAndDates() throws Exception {
        String s = svg(lab2, RenderOptions.of(View.gantt).withColumns(List.of("name", "wbs", "successors", "Field.notes"))
                .withDateFormat("dd.MM.yy HH:mm"), "lab2_columns.svg");
        assertThat(s).contains(">WBS<", ">Successors<", ">Notes<", ">10SS+2 days;11<")
                .doesNotContain(">Duration<", ">Predecessors<");

        String dates = svg(lab2, RenderOptions.of(View.gantt).withDateFormat("dd.MM.yy HH:mm"), "lab2_dates.svg");
        assertThat(dates).contains(">12.10.26 08:00<").doesNotContain(">10/12/26, 8:00 AM<");

        DiagramRenderer.Result full = render(lab2, RenderOptions.of(View.gantt), "lab2_full.png");
        DiagramRenderer.Result window = render(lab2, RenderOptions.of(View.gantt).withWindow(
                LocalDateTime.of(2026, 10, 5, 0, 0), LocalDateTime.of(2026, 10, 25, 0, 0)), "lab2_window.png");
        DiagramRenderer.Result weeks = render(lab2, RenderOptions.of(View.gantt)
                .withScale(RenderOptions.Scale.weeks), "lab2_weeks.png");
        assertThat(window.totalWidth()).isLessThan(full.totalWidth() - 700);
        assertThat(weeks.totalWidth()).isLessThan(full.totalWidth() - 700);
    }

    @Test
    void badOptionsAreReported() {
        assertThatThrownBy(() -> render(lab2, RenderOptions.of(View.gantt).withColumns(List.of("name", "colour")),
                "x.png")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("unknown column \"colour\"").hasMessageContaining("resource_names");
        assertThatThrownBy(() -> render(lab2, RenderOptions.of(View.gantt).withDateFormat("dd.qq"), "x.png"))
                .hasMessageContaining("bad date format");
        assertThatThrownBy(() -> render(lab2, RenderOptions.of(View.gantt), "x.jpg"))
                .hasMessageContaining(".png or .svg");
    }

    @Test
    void networkShowsEveryTaskAndIsCutBetweenBoxes() throws Exception {
        String s = svg(lab2, RenderOptions.of(View.network), "lab2_network.svg");
        assertThat(s).contains(">Початок проєкту<", ">Проміжний результат 1<", ">Завершення проєкту<", ">Duration<",
                ">4.75 days<", ">10/12/26, 8:00 AM<");
        String wide = svg(lab2, RenderOptions.of(View.network).withBoxWidth(420), "lab2_network_wide.svg");
        assertThat(wide).contains(">Визначення контрольних параметрів і порогів<"); // fits a 420 px box (DejaVu Sans on Linux is wider than Windows fonts)

        DiagramRenderer.Result pages = render(lab2, RenderOptions.of(View.network).withMaxWidth(950),
                "lab2_network.png");
        assertThat(pages.files()).hasSizeGreaterThan(3);
        for (Path f : pages.files()) {
            BufferedImage img = ImageIO.read(f.toFile());
            assertThat(img.getWidth()).isLessThanOrEqualTo(950);
            // no box is cut: the page edges (inside the frame) cross no red or blue box outline
            for (int x : new int[] {1, img.getWidth() - 2}) {
                for (int y = 1; y < img.getHeight() - 1; y++) {
                    int rgb = img.getRGB(x, y) & 0xFFFFFF;
                    assertThat(rgb).as(f + " x=" + x + " y=" + y).isNotIn(0xFF0000, 0x0000FF);
                }
            }
        }
    }

    @Test
    void wbsShowsTheOutline() throws Exception {
        String s = svg(COURSEWORK, RenderOptions.of(View.wbs).withBoxWidth(260), "coursework_wbs.svg");
        assertThat(s).contains(">Визначення вимог<", ">Проєктування BSMS<", ">Початок проєкту<", ">Cost<");
    }

    @Test
    void courseWorkGanttShowsResourcesAndFitsTheirLabels() throws Exception {
        String s = svg(COURSEWORK, RenderOptions.of(View.gantt).withScale(RenderOptions.Scale.weeks),
                "coursework_gantt.svg");
        assertThat(s).contains(">Resource Names<", ">Backend-розробник;DevOps-інженер;Серверний хостинг<");
        DiagramRenderer.Result r = render(COURSEWORK, RenderOptions.of(View.gantt)
                .withScale(RenderOptions.Scale.weeks), "coursework_gantt.png");
        BufferedImage img = ImageIO.read(r.files().get(0).toFile());
        // the longest bar label (row 15) ends before the right edge: the last columns are empty
        for (int y = 40; y < img.getHeight() - 2; y++) {
            for (int x = img.getWidth() - 12; x < img.getWidth() - 2; x++) {
                int rgb = img.getRGB(x, y) & 0xFFFFFF;
                assertThat((rgb >> 16) & 0xFF).as("x=" + x + " y=" + y).isGreaterThan(150);
            }
        }
    }

    @Test
    void lab3ResourceSheetListsEveryResource() throws Exception {
        String s = svg(lab3, RenderOptions.of(View.resource_sheet), "lab3_resource_sheet.svg");
        assertThat(s).contains(">Name<", ">Max. Units<", ">Standard Rate<", ">Cost Per Use<", ">Base Calendar<")
                .contains(">Менеджер проєкту<", ">Ліцензії ПЗ<", ">Комплект датчиків<", ">Material<", ">Work<")
                .contains(">$550.00/hour<", ">$240000.00<", ">П&apos;ятиденка<", ">Управління<");
        DiagramRenderer.Result png = render(lab3, RenderOptions.of(View.resource_sheet), "lab3_resource_sheet.png");
        BufferedImage img = ImageIO.read(png.files().get(0).toFile());
        assertThat(img.getWidth()).isLessThan(1600); // the table only, no Gantt area
        assertThat(img.getHeight()).isGreaterThan(14 * 18);
        // a narrower sheet with chosen columns
        String narrow = svg(lab3, RenderOptions.of(View.resource_sheet).withColumns(List.of("name", "type",
                "standard_rate")), "lab3_resource_sheet_narrow.svg");
        assertThat(narrow).contains(">Standard Rate<").doesNotContain(">Base Calendar<");
        assertThatThrownBy(() -> render(lab3, RenderOptions.of(View.resource_sheet).withColumns(List.of("duration")),
                "x.svg")).hasMessageContaining("unknown resource-sheet column \"duration\"");
    }

    @Test
    void lab3RbsAndGanttShowResources() throws Exception {
        String rbs = svg(lab3, RenderOptions.of(View.rbs), "lab3_rbs.svg");
        assertThat(rbs).contains(">Менеджер проєкту<", ">Бізнес-аналітик<", ">QA-інженер<", ">$240000.00<");
        String gantt = svg(lab3, RenderOptions.of(View.gantt).withScale(RenderOptions.Scale.weeks), "lab3_gantt.svg");
        assertThat(gantt).contains("Менеджер проєкту;Бізнес-аналітик", "Інженер IoT;Комплект датчиків");
        assertThatThrownBy(() -> render(lab1, RenderOptions.of(View.rbs), "lab1_rbs.svg"))
                .hasMessageContaining("the rbs view needs resources");
    }

    /** The Lab 4 file: Lab 3 with the gateway on «Інженер IoT» too (examples/lab4_changes.yaml). */
    private static Path lab4() throws Exception {
        Path out = tmp.resolve("lab4.pod");
        if (!Files.exists(out)) {
            PodSession s = PodSession.open(lab3);
            librelib.engine.Applier.apply(s, SpecIO.readChanges(Path.of("examples/lab4_changes.yaml")));
            s.save(out, false);
        }
        return out;
    }

    private static boolean isRed(int rgb) {
        int r = (rgb >> 16) & 0xff;
        int g = (rgb >> 8) & 0xff;
        int b = rgb & 0xff;
        return r > 200 && g < 60 && b < 60;
    }

    private static int redPixels(BufferedImage img) {
        int n = 0;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                n += isRed(img.getRGB(x, y)) ? 1 : 0;
            }
        }
        return n;
    }

    @Test
    void lab4ResourceChartShowsTheOverallocation() throws Exception {
        Path pod = lab4();
        String s = svg(pod, RenderOptions.of(View.resource_chart), "lab4_resource_chart.svg");
        assertThat(s).contains("Resource chart: BSMS, hours per day, 2026-10-06 … 2026-12-21",
                "Інженер IoT: 222 h, peak 200% of 100%, over-allocated", "Менеджер проєкту: 16 h, peak 100% of 100%",
                ">10.2026<", ">11.2026<", ">16 h<");
        assertThat(s).doesNotContain("Комплект датчиків"); // material: no timephased work
        DiagramRenderer.Result one = render(pod, RenderOptions.of(View.resource_chart)
                .withResources(List.of("ioteng")).withBy(Period.week), "lab4_resource_chart_ioteng.png");
        BufferedImage img = ImageIO.read(one.files().get(0).toFile());
        assertThat(redPixels(img)).as("the hours above 40 h in the week of 16.11").isGreaterThan(500);
        // a resource without conflict has no red bars
        DiagramRenderer.Result pm = render(pod, RenderOptions.of(View.resource_chart)
                .withResources(List.of("pm")), "lab4_resource_chart_pm.png");
        assertThat(redPixels(ImageIO.read(pm.files().get(0).toFile()))).as("the legend's red square only")
                .isLessThanOrEqualTo(11 * 11);
        // pages: whole charts for slices of the days, the same width limit
        DiagramRenderer.Result paged = render(pod, RenderOptions.of(View.resource_chart)
                .withResources(List.of("ioteng")).withMaxWidth(950), "lab4_resource_chart_paged.png");
        assertThat(paged.files()).hasSizeGreaterThan(1);
        for (Path f : paged.files()) {
            assertThat(ImageIO.read(f.toFile()).getWidth()).isLessThanOrEqualTo(950);
        }
        String page2 = Files.readString(render(pod, RenderOptions.of(View.resource_chart)
                .withResources(List.of("ioteng")).withMaxWidth(950), "lab4_resource_chart_paged.svg").files().get(1),
                StandardCharsets.UTF_8);
        assertThat(page2).contains("(page 2 of", "Інженер IoT: 222 h");
    }

    @Test
    void lab4UsageTables() throws Exception {
        Path pod = lab4();
        String ru = svg(pod, RenderOptions.of(View.resource_usage).withBy(Period.week), "lab4_resource_usage.svg");
        assertThat(ru).contains("Resource usage: BSMS, hours per week (Monday to Sunday)", ">Інженер IoT<", ">222<",
                ">200%<", ">80<", "Налаштування шлюзу", ">16.11<");
        DiagramRenderer.Result png = render(pod, RenderOptions.of(View.resource_usage).withBy(Period.week),
                "lab4_resource_usage.png");
        assertThat(redPixels(ImageIO.read(png.files().get(0).toFile()))).isPositive(); // 80 and 200% in red
        String tu = svg(pod, RenderOptions.of(View.task_usage).withBy(Period.month), "lab4_task_usage.svg");
        assertThat(tu).contains("Task usage: BSMS, hours per month", ">Розгортання пілотної інфраструктури<",
                ">Бізнес-аналітик<", ">2026<", ">10<", ">11<", ">12<");
        DiagramRenderer.Result days = render(pod, RenderOptions.of(View.task_usage).withMaxWidth(950),
                "lab4_task_usage_days.png");
        assertThat(days.files()).hasSizeGreaterThan(2);
        for (Path f : days.files()) {
            assertThat(ImageIO.read(f.toFile()).getWidth()).isLessThanOrEqualTo(950);
        }
        // a range of days: the period of the conflict only
        String window = svg(pod, RenderOptions.of(View.resource_usage).withResources(List.of("Інженер IoT"))
                .withWindow(LocalDateTime.of(2026, 11, 13, 0, 0), LocalDateTime.of(2026, 11, 24, 0, 0)),
                "lab4_resource_usage_conflict.svg");
        assertThat(window).contains("2026-11-13 … 2026-11-24", ">16<", ">14<").doesNotContain(">Менеджер проєкту<");
        assertThatThrownBy(() -> render(lab1, RenderOptions.of(View.resource_usage), "x.svg"))
                .hasMessageContaining("the resource-usage view needs resources");
    }

    private static int dpiOf(Path png) throws IOException {
        try (ImageInputStream in = ImageIO.createImageInputStream(png.toFile())) {
            ImageReader reader = ImageIO.getImageReaders(in).next();
            reader.setInput(in);
            IIOMetadata meta = reader.getImageMetadata(0);
            Element root = (Element) meta.getAsTree("javax_imageio_png_1.0");
            Element phys = (Element) root.getElementsByTagName("pHYs").item(0);
            long ppm = Long.parseLong(phys.getAttribute("pixelsPerUnitXAxis"));
            reader.dispose();
            return (int) Math.round(ppm * 0.0254);
        }
    }
}
