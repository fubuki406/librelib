package librelib.render;

import org.jfree.svg.SVGGraphics2D;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOInvalidTreeException;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Turns a painted drawing into PNG or SVG pages. No ProjectLibre.
 *
 * <p>The whole drawing is painted once ({@link #paint}); pages are then cut out of it: cropped from the raster for
 * PNG, and as windows ({@code <svg viewBox>}) onto one shared copy of the drawing for SVG. Painting each page with a
 * clip does not work: ProjectLibre's Gantt renderer replaces the clip while it paints.
 */
public final class ImageOutput {

    public enum Format { PNG, SVG }

    /** A painted drawing, {@code width} × {@code height} pixels at 96 dpi. */
    public sealed interface Drawing permits Raster, Vector {
        int width();

        int height();
    }

    /** {@code image} has {@code dpi / 96} times the pixels of the drawing. */
    record Raster(BufferedImage image, int width, int height, int dpi) implements Drawing {}

    /** {@code svg} is a complete {@code <svg>} element. */
    record Vector(String svg, String document, int width, int height) implements Drawing {}

    private ImageOutput() {}

    /** The format named by the file extension. */
    public static Format format(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".png")) {
            return Format.PNG;
        }
        if (name.endsWith(".svg")) {
            return Format.SVG;
        }
        throw new IllegalArgumentException("the output must end in .png or .svg: " + file);
    }

    /** {@code gantt.png} → {@code gantt-2.png}. */
    public static Path pageFile(Path output, int page) {
        String name = output.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return output.resolveSibling(name.substring(0, dot) + "-" + page + name.substring(dot));
    }

    /** Paints a drawing on a white background, with a black current colour (see {@link DiagramRenderer}). */
    public static Drawing paint(Format format, int width, int height, int dpi, Consumer<Graphics2D> painter) {
        if (format == Format.SVG) {
            SVGGraphics2D g = new SVGGraphics2D(width, height);
            prepare(g, width, height);
            painter.accept(g);
            g.dispose();
            return new Vector(g.getSVGElement(), g.getSVGDocument(), width, height);
        }
        double factor = factor(dpi);
        BufferedImage image = new BufferedImage((int) Math.ceil(width * factor), (int) Math.ceil(height * factor),
                BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.scale(factor, factor);
        prepare(g, width, height);
        painter.accept(g);
        g.dispose();
        return new Raster(image, width, height, dpi);
    }

    /** Writes the whole drawing. */
    public static void write(Drawing d, Path file) throws IOException {
        createParent(file);
        switch (d) {
            case Vector v -> Files.writeString(file, v.document(), StandardCharsets.UTF_8);
            case Raster r -> writePng(r.image(), r.dpi(), file);
        }
    }

    /**
     * Writes one page: {@code [0, left)} of the drawing followed by {@code [x, x + width)}, with a frame around the
     * page (the drawing's own frame is cut off by the slicing).
     */
    public static void writePage(Drawing d, Pages.Page page, Path file) throws IOException {
        createParent(file);
        int pw = page.pageWidth() + 1;
        int h = d.height();
        switch (d) {
            case Vector v -> Files.writeString(file, svgPage(v, page, pw, h), StandardCharsets.UTF_8);
            case Raster r -> {
                double f = factor(r.dpi());
                BufferedImage out = new BufferedImage(px(pw, f), px(h, f), BufferedImage.TYPE_INT_RGB);
                Graphics2D g = out.createGraphics();
                g.setColor(Color.WHITE);
                g.fillRect(0, 0, out.getWidth(), out.getHeight());
                BufferedImage src = r.image();
                if (page.left() > 0) {
                    copy(g, src, 0, px(page.left(), f), 0);
                }
                copy(g, src, px(page.x(), f), px(page.x() + page.width() + 1, f), px(page.left(), f));
                g.scale(f, f);
                g.setColor(Color.BLACK);
                g.drawRect(0, 0, pw - 1, h - 1);
                g.dispose();
                writePng(out, r.dpi(), file);
            }
        }
    }

    private static void copy(Graphics2D g, BufferedImage src, int x0, int x1, int dx) {
        int to = Math.min(x1, src.getWidth());
        if (to > x0) {
            g.drawImage(src.getSubimage(x0, 0, to - x0, src.getHeight()), dx, 0, null);
        }
    }

    static String svgPage(Vector v, Pages.Page page, int pw, int h) {
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
                .append("<svg xmlns=\"http://www.w3.org/2000/svg\" xmlns:xlink=\"http://www.w3.org/1999/xlink\"")
                .append(" width=\"").append(pw).append("\" height=\"").append(h)
                .append("\" viewBox=\"0 0 ").append(pw).append(' ').append(h).append("\">\n")
                .append("<defs><g id=\"librelib-drawing\">").append(v.svg()).append("</g></defs>\n")
                .append("<rect x=\"0\" y=\"0\" width=\"").append(pw).append("\" height=\"").append(h)
                .append("\" fill=\"white\"/>\n");
        if (page.left() > 0) {
            window(sb, 0, 0, page.left(), h);
        }
        window(sb, page.left(), page.x(), page.width() + 1, h);
        sb.append("<rect x=\"0.5\" y=\"0.5\" width=\"").append(pw - 1).append("\" height=\"").append(h - 1)
                .append("\" fill=\"none\" stroke=\"black\"/>\n</svg>\n");
        return sb.toString();
    }

    /** A nested viewport at {@code x} showing the drawing from {@code srcX}; it clips to its own size. */
    private static void window(StringBuilder sb, int x, int srcX, int width, int h) {
        sb.append("<svg x=\"").append(x).append("\" y=\"0\" width=\"").append(width).append("\" height=\"").append(h)
                .append("\" viewBox=\"").append(srcX).append(" 0 ").append(width).append(' ').append(h)
                .append("\" overflow=\"hidden\"><use xlink:href=\"#librelib-drawing\"/></svg>\n");
    }

    private static double factor(int dpi) {
        return dpi / (double) RenderOptions.BASE_DPI;
    }

    private static int px(int logical, double f) {
        return (int) Math.ceil(logical * f);
    }

    private static void createParent(Path file) throws IOException {
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
    }

    private static void prepare(Graphics2D g, int width, int height) {
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, width, height);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setColor(Color.BLACK);
    }

    /** PNG with its resolution recorded (pHYs), so documents place it at its physical size. */
    private static void writePng(BufferedImage image, int dpi, Path file) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("png").next();
        try (ImageOutputStream out = ImageIO.createImageOutputStream(Files.newOutputStream(file))) {
            ImageWriteParam param = writer.getDefaultWriteParam();
            IIOMetadata meta = writer.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(image), param);
            String ppm = Long.toString(Math.round(dpi / 0.0254));
            IIOMetadataNode phys = new IIOMetadataNode("pHYs");
            phys.setAttribute("pixelsPerUnitXAxis", ppm);
            phys.setAttribute("pixelsPerUnitYAxis", ppm);
            phys.setAttribute("unitSpecifier", "meter");
            IIOMetadataNode root = new IIOMetadataNode("javax_imageio_png_1.0");
            root.appendChild(phys);
            try {
                meta.mergeTree("javax_imageio_png_1.0", root);
            } catch (IIOInvalidTreeException e) {
                throw new IOException("cannot record the PNG resolution: " + e.getMessage(), e);
            }
            writer.setOutput(out);
            writer.write(null, new IIOImage(image, null, meta), param);
        } finally {
            writer.dispose();
        }
    }
}
