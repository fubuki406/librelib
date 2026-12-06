package librelib.render;

import librelib.render.RenderOptions.View;
import librelib.report.Period;
import librelib.report.Usage;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The Lab 4 diagrams drawn from usage records (no ProjectLibre): layout, colours, options, resource choice. */
class UsageDiagramsTest {

    /** Four days, one resource on two tasks, over-allocated on the third day; a second resource without work. */
    static Usage sample() {
        Usage.ResourceUsage r = new Usage.ResourceUsage(4, "ioteng", "Інженер IoT", "100%", 32,
                List.of(8d, 0d, 16d, 8d), List.of(8d, 0d, 8d, 8d), "200%", true, List.of(
                new Usage.Line(13, "points", "Розгортання восьми контрольних точок", 24, List.of(8d, 0d, 8d, 8d)),
                new Usage.Line(14, "gateway", "Шлюз", 8, List.of(0d, 0d, 8d, 0d))));
        Usage.ResourceUsage idle = new Usage.ResourceUsage(9, "gw", "Інженер IoT (шлюз)", "100%", 0,
                List.of(0d, 0d, 0d, 0d), List.of(8d, 0d, 8d, 8d), null, false, List.of());
        Usage.TaskUsage t = new Usage.TaskUsage(13, "points", "Розгортання восьми контрольних точок", 0, false, 24,
                List.of(8d, 0d, 8d, 8d), List.of(new Usage.Line(4, "ioteng", "Інженер IoT", 24, List.of(8d, 0d, 8d, 8d))));
        Usage.Overallocation o = new Usage.Overallocation(4, "ioteng", "Інженер IoT", "2026-11-16", "2026-11-16", 1,
                "200%", "100%", 16, 8, List.of(13L, 14L), List.of("a", "b"));
        return new Usage("day", List.of("2026-11-14", "2026-11-15", "2026-11-16", "2026-11-17"), List.of(r, idle),
                List.of(t), List.of(o));
    }

    private static BufferedImage paint(Diagram d) {
        BufferedImage img = new BufferedImage(d.width() + 1, d.height() + 1, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.BLACK);
        d.paint(g);
        g.dispose();
        return img;
    }

    private static int count(BufferedImage img, Color c) {
        int n = 0;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                if (img.getRGB(x, y) == c.getRGB()) {
                    n++;
                }
            }
        }
        return n;
    }

    @Test
    void chartDrawsWorkOverAndAvailability() {
        ResourceChart chart = new ResourceChart(sample(), List.of(), "Resource chart", null);
        // only resources with work get a panel
        ResourceChart both = new ResourceChart(sample(), List.of("ioteng", "gw"), "Resource chart", null);
        assertThat(both.height()).isGreaterThan(chart.height());
        assertThat(chart.fixedWidth() + 4 * chart.column()).isLessThanOrEqualTo(chart.width());
        assertThat(chart.fixedLeft()).isPositive();
        assertThat(chart.keepTogether()).hasSize(4);
        BufferedImage img = paint(chart);
        assertThat(count(img, UsageLayout.OVER)).as("red: the 8 h above what is available on 16.11").isGreaterThan(100);
        assertThat(count(img, UsageLayout.WORK)).isGreaterThan(300);
        assertThat(count(img, UsageLayout.AVAILABLE)).isGreaterThan(50);
        assertThat(count(img, UsageLayout.OVER_BACKGROUND)).isPositive();
        // a resource asked for by ref is drawn even without work
        assertThat(paint(new ResourceChart(sample(), List.of("gw"), "x", null)).getHeight()).isPositive();
    }

    @Test
    void chartNeedsWork() {
        Usage u = sample();
        Usage idleOnly = new Usage(u.by(), u.periods(), List.of(u.resources().get(1)), null, List.of());
        assertThatThrownBy(() -> new ResourceChart(idleOnly, List.of(), "x", null))
                .hasMessageContaining("no work resource has work");
    }

    @Test
    void tablesMarkOverallocatedCells() {
        UsageTable resources = UsageTable.resources(sample(), List.of(), "Resource usage");
        UsageTable tasks = UsageTable.tasks(sample(), "Task usage");
        assertThat(resources.height()).isGreaterThan(tasks.height()); // 2 resources + 2 assignments vs 1 + 1 rows
        assertThat(resources.fixedLeft()).isEqualTo(resources.fixedWidth());
        assertThat(count(paint(resources), UsageLayout.OVER_BACKGROUND)).isPositive();
        assertThat(count(paint(tasks), UsageLayout.OVER_BACKGROUND)).isZero();
        assertThat(UsageTable.resources(sample(), List.of("#9"), "x").height()).isLessThan(resources.height());
    }

    @Test
    void resourceRefs() {
        Usage u = sample();
        assertThat(UsageLayout.select(u, List.of(), true)).extracting(Usage.ResourceUsage::id).containsExactly(4L);
        assertThat(UsageLayout.select(u, List.of(), false)).hasSize(2);
        assertThat(UsageLayout.select(u, List.of("Інженер IoT (шлюз)", "#4", "ioteng"), false))
                .extracting(Usage.ResourceUsage::id).containsExactly(9L, 4L);
        assertThatThrownBy(() -> UsageLayout.select(u, List.of("kit"), false))
                .hasMessageContaining("no work resource \"kit\"")
                .hasMessageContaining("#4 Інженер IoT, #9 Інженер IoT (шлюз)");
    }

    @Test
    void labelsAndScale() {
        assertThat(UsageLayout.label("day", "2026-11-06")).isEqualTo("06");
        assertThat(UsageLayout.label("week", "2026-11-02")).isEqualTo("02.11");
        assertThat(UsageLayout.label("month", "2026-11-01")).isEqualTo("11");
        assertThat(UsageLayout.group("week", "2026-11-02")).isEqualTo("11.2026");
        assertThat(UsageLayout.group("month", "2026-11-01")).isEqualTo("2026");
        assertThat(UsageLayout.weekend("day", "2026-11-14")).isTrue();
        assertThat(UsageLayout.weekend("week", "2026-11-14")).isFalse();
        assertThat(UsageLayout.hours(2.5)).isEqualTo("2.5");
        assertThat(ResourceChart.niceStep(16)).isEqualTo(4);
        assertThat(ResourceChart.niceStep(80)).isEqualTo(20);
        assertThat(ResourceChart.niceStep(0)).isEqualTo(1);
    }

    @Test
    void options() {
        RenderOptions chart = RenderOptions.of(View.resource_chart).withBy(Period.week).withResources(List.of("pm"));
        assertThat(chart.by()).isEqualTo(Period.week);
        assertThat(View.parse("resource-chart")).isEqualTo(View.resource_chart);
        assertThat(View.task_usage.isUsage()).isTrue();
        assertThat(View.task_usage.isResourceView()).isFalse();
        assertThat(View.resource_usage.isResourceView()).isTrue();
        LocalDateTime day = LocalDateTime.of(2026, 11, 16, 0, 0);
        assertThat(chart.withWindow(day, day).from()).isEqualTo(day); // one day is a valid usage range
        assertThatThrownBy(() -> RenderOptions.of(View.gantt).withWindow(day, day))
                .hasMessageContaining("--from must be before --to");
        assertThatThrownBy(() -> RenderOptions.of(View.gantt).withBy(Period.day))
                .hasMessageContaining("--by goes with");
        assertThatThrownBy(() -> RenderOptions.of(View.task_usage).withResources(List.of("pm")))
                .hasMessageContaining("--resource goes with");
        assertThatThrownBy(() -> View.parse("histogram")).hasMessageContaining("resource-chart, resource-usage");
    }
}
