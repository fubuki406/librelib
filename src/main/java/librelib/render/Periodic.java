package librelib.render;

/**
 * A usage diagram with one column per period. Wide ones are paged by periods: every page is a complete diagram
 * (title, legend, axis or table) for a slice of the periods, instead of a crop of one wide drawing (D53).
 */
interface Periodic extends Diagram {

    /** Width of everything except the period columns. */
    int fixedWidth();

    /** Width of one period column. */
    int column();
}
