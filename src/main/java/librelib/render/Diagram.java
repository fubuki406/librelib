package librelib.render;

import java.awt.Graphics2D;
import java.util.List;

/** A laid-out diagram, ready to paint at its natural size (1 unit = 1 pixel at 96 dpi). */
interface Diagram {

    int width();

    int height();

    /** Width of a left part that every page repeats (the Gantt table); 0 if none. */
    int fixedLeft();

    /** X-ranges that page cuts should avoid (network boxes). */
    List<Pages.Span> keepTogether();

    /** Paints the whole diagram with its top-left corner at the origin. */
    void paint(Graphics2D g);
}
