package librelib.render;

import librelib.render.Pages.Page;
import librelib.render.Pages.Span;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PagesTest {

    @Test
    void narrowDrawingIsOnePage() {
        assertThat(Pages.split(800, 300, 1000, List.of())).containsExactly(new Page(0, 0, 800));
        assertThat(Pages.split(5000, 300, 0, List.of())).containsExactly(new Page(0, 0, 5000));
    }

    @Test
    void ganttRepeatsTheTableOnEveryPage() {
        List<Page> pages = Pages.split(2000, 600, 1000, List.of());
        // slices of 1000 - 600 - 1 (frame) = 399 px cover [600, 2000)
        assertThat(pages).containsExactly(new Page(600, 600, 399), new Page(600, 999, 399),
                new Page(600, 1398, 399), new Page(600, 1797, 203));
        assertThat(pages).allSatisfy(p -> assertThat(p.pageWidth() + 1).isLessThanOrEqualTo(1000));
    }

    @Test
    void tooWideTableIsNotRepeated() {
        List<Page> pages = Pages.split(1500, 900, 1000, List.of());
        assertThat(pages).extracting(Page::left).containsOnly(0);
        assertThat(pages.get(0)).isEqualTo(new Page(0, 0, 999));
        assertThat(pages.get(1)).isEqualTo(new Page(0, 999, 501));
    }

    @Test
    void cutsAvoidBoxes() {
        // boxes at 80-180, 250-450 (crosses 499? no), 480-620 (crosses the natural cut at 499)
        List<Span> boxes = List.of(new Span(80, 180), new Span(250, 450), new Span(480, 620));
        List<Page> pages = Pages.split(1000, 0, 500, boxes);
        assertThat(pages.get(0)).isEqualTo(new Page(0, 0, 480));
        assertThat(pages.get(1).x()).isEqualTo(480);
        assertThat(pages).extracting(p -> p.x() + p.width()).last().isEqualTo(1000);
    }

    @Test
    void overlappingBoxesMoveTheCutFurther() {
        assertThat(Pages.cutBefore(500, 0, List.of(new Span(450, 520), new Span(400, 460)))).isEqualTo(400);
    }

    @Test
    void boxWiderThanThePageIsCutAnyway() {
        assertThat(Pages.cutBefore(500, 100, List.of(new Span(50, 900)))).isEqualTo(500);
    }

    @Test
    void outputNamesAndFormats() {
        assertThat(ImageOutput.pageFile(Path.of("out", "gantt.png"), 2)).isEqualTo(Path.of("out", "gantt-2.png"));
        assertThat(ImageOutput.format(Path.of("a.PNG"))).isEqualTo(ImageOutput.Format.PNG);
        assertThat(ImageOutput.format(Path.of("a.svg"))).isEqualTo(ImageOutput.Format.SVG);
        assertThatThrownBy(() -> ImageOutput.format(Path.of("a.pdf"))).hasMessageContaining(".png or .svg");
    }

    @Test
    void svgPageShowsTwoWindowsOntoOneDrawing() {
        ImageOutput.Vector v = new ImageOutput.Vector("<svg><text>x</text></svg>", "", 2000, 300);
        String page = ImageOutput.svgPage(v, new Page(600, 999, 399), 1000, 300);
        assertThat(page).contains("width=\"1000\" height=\"300\"",
                "<svg x=\"0\" y=\"0\" width=\"600\" height=\"300\" viewBox=\"0 0 600 300\"",
                "<svg x=\"600\" y=\"0\" width=\"400\" height=\"300\" viewBox=\"999 0 400 300\"");
        assertThat(page.split("<text>x</text>", -1)).hasSize(2); // the drawing is stored once
    }

    @Test
    void options() {
        assertThat(RenderOptions.Scale.parse("Weeks")).isEqualTo(RenderOptions.Scale.weeks);
        assertThat(RenderOptions.Scale.days.index).isEqualTo(2); // the GUI's default timescale
        assertThatThrownBy(() -> RenderOptions.Scale.parse("years")).hasMessageContaining("[hours, days");
        assertThatThrownBy(() -> RenderOptions.of(RenderOptions.View.network).withZoom(3))
                .hasMessageContaining("between -3 and 2");
        assertThatThrownBy(() -> RenderOptions.of(RenderOptions.View.gantt).withDpi(10)).hasMessageContaining("dpi");
        assertThatThrownBy(() -> RenderOptions.of(RenderOptions.View.wbs).withBoxWidth(20))
                .hasMessageContaining("box width");
        assertThatThrownBy(() -> RenderOptions.of(RenderOptions.View.gantt).withWindow(
                java.time.LocalDateTime.of(2026, 10, 2, 0, 0), java.time.LocalDateTime.of(2026, 10, 1, 0, 0)))
                .hasMessageContaining("--from must be before --to");
    }
}
