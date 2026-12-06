package librelib.render;

import java.util.ArrayList;
import java.util.List;

/**
 * Splits a wide drawing into pages no wider than a maximum. Pure arithmetic, no ProjectLibre.
 *
 * <p>A drawing has an optional fixed left part (the Gantt table), repeated on every page, and a scrolling part
 * that is cut into slices. Cuts avoid the given "keep together" x-ranges (network boxes) where possible.
 */
public final class Pages {

    /**
     * One page: the left part {@code [0, left)} followed by the slice {@code [x, x + width)} of the drawing.
     */
    public record Page(int left, int x, int width) {
        public int pageWidth() {
            return left + width;
        }
    }

    /** An x-range that a cut should not go through. */
    public record Span(int from, int to) {}

    /** Smallest slice worth a page next to a repeated left part; below it the left part is not repeated. */
    static final int MIN_SLICE = 200;

    private Pages() {}

    /**
     * @param total    drawing width
     * @param left     width of the fixed left part (0 = none)
     * @param maxWidth maximum page width; 0 = no limit
     * @param keep     x-ranges not to cut through (may be empty)
     */
    public static List<Page> split(int total, int left, int maxWidth, List<Span> keep) {
        if (maxWidth <= 0 || total <= maxWidth) {
            return List.of(new Page(0, 0, total));
        }
        int fixed = left;
        if (maxWidth - left < MIN_SLICE) {
            fixed = 0; // the left part alone fills the page: just tile the whole drawing
        }
        int slice = maxWidth - fixed - 1; // -1: the page frame
        List<Page> pages = new ArrayList<>();
        int x = fixed;
        boolean first = true;
        while (x < total) {
            int end = Math.min(total, x + slice);
            if (end < total) {
                end = cutBefore(end, x, keep);
            }
            pages.add(new Page(fixed, x, end - x));
            x = end;
            first = false;
        }
        if (first) {
            pages.add(new Page(fixed, fixed, 0));
        }
        return pages;
    }

    /** The largest cut in {@code (start, limit]} that is outside every span; {@code limit} if there is none. */
    static int cutBefore(int limit, int start, List<Span> keep) {
        int cut = limit;
        boolean moved = true;
        while (moved) {
            moved = false;
            for (Span s : keep) {
                if (s.from() < cut && cut < s.to()) {
                    cut = s.from();
                    moved = true;
                }
            }
        }
        return cut > start ? cut : limit;
    }
}
