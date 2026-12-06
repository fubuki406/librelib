package librelib.render;

import com.projectlibre1.offline_graphics.NetworkSVGRenderer;
import com.projectlibre1.pm.graphic.model.cache.GraphicNode;
import com.projectlibre1.pm.graphic.model.cache.NodeModelCache;
import com.projectlibre1.pm.graphic.model.cache.NodeModelCacheFactory;
import com.projectlibre1.pm.graphic.model.cache.ReferenceNodeModelCache;
import com.projectlibre1.pm.graphic.network.NetworkParamsImpl;
import com.projectlibre1.pm.task.Project;

import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.geom.GeneralPath;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * The network (PERT) diagram, the WBS chart or the RBS chart, drawn by ProjectLibre's {@link NetworkSVGRenderer} with
 * the same node filters as the GUI's File &gt; Print ({@code PrintDocumentFactory}): "Network", "WBS" and "RBS".
 */
final class NetworkDiagram implements Diagram {

    /** Room kept around each box when cutting pages. */
    static final int MARGIN = 8;

    private final boolean pert;
    private final boolean rbs;
    private final NetworkSVGRenderer renderer;
    private final NetworkParamsImpl params;
    private final NodeModelCache cache;

    NetworkDiagram(Project project, RenderOptions options) {
        pert = options.view() == RenderOptions.View.network;
        rbs = options.view() == RenderOptions.View.rbs;
        // RBS: the resource outline, as the GUI's print of the RBS view (PrintDocumentFactory)
        ReferenceNodeModelCache ref = rbs
                ? NodeModelCacheFactory.createResourceNodeModelCache(project.getResourcePool(), project.getResourceModel())
                // tasks: the GUI's task model (assignment nodes included, D61), as DocumentFrame builds its views
                : NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
        cache = NodeModelCacheFactory.getInstance().createFilteredCache(ref, pert ? "Network" : rbs ? "RBS" : "WBS",
                null);
        renderer = new NetworkSVGRenderer();
        renderer.init(project, cache, pert ? NetworkSVGRenderer.PERT : rbs ? NetworkSVGRenderer.RBS : NetworkSVGRenderer.WBS,
                options.zoom());
        params = (NetworkParamsImpl) renderer.getParams();
    }

    @Override
    public int width() {
        return renderer.getCanvasSize().width;
    }

    @Override
    public int height() {
        return renderer.getCanvasSize().height;
    }

    @Override
    public int fixedLeft() {
        return 0;
    }

    /** The boxes' x-ranges, so that pages are cut between boxes. */
    @Override
    public List<Pages.Span> keepTogether() {
        List<Pages.Span> spans = new ArrayList<>();
        for (Iterator<?> it = cache.getIterator(); it.hasNext(); ) {
            GraphicNode node = (GraphicNode) it.next();
            GeneralPath shape = pert ? node.getPertShape() : node.getXbsShape();
            if (shape == null) {
                continue;
            }
            Rectangle b = params.scale(shape).getBounds();
            // the thick box outline is drawn centred on the shape: keep a margin around it
            spans.add(new Pages.Span(b.x - MARGIN, b.x + b.width + MARGIN));
        }
        return spans;
    }

    @Override
    public void paint(Graphics2D g) {
        renderer.paint(g);
    }
}
