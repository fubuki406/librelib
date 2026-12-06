import sys, traceback
sys.path.insert(0, ".")
sys.stdout.reconfigure(encoding='utf-8')
from librelib_poc import engine
engine.start(verbose='-v' in sys.argv)
from java.awt.image import BufferedImage
from java.awt import Color, RenderingHints
from java.io import File
from javax.imageio import ImageIO
from com.projectlibre1.pm.graphic.model.cache import NodeModelCacheFactory
from com.projectlibre1.offline_graphics import GanttSVGRenderer, NetworkSVGRenderer
from java.awt import Font
from com.projectlibre1.pm.graphic.spreadsheet.renderer import FontManager
FontManager.setOfflineDefaultFont(Font("SansSerif", Font.PLAIN, 11))
p = engine.open_project(sys.argv[1])
ref = NodeModelCacheFactory.createTaskNodeModelCache(p, p.getTaskOutline())
for name, R in [("gantt", GanttSVGRenderer), ("pert", NetworkSVGRenderer)]:
    try:
        r = R(); r.init(p, ref)
        d = r.getCanvasSize(); print(name, d.width, d.height)
        img = BufferedImage(d.width + 1, d.height + 1, BufferedImage.TYPE_INT_RGB)
        g = img.createGraphics(); g.setColor(Color.WHITE); g.fillRect(0, 0, d.width + 1, d.height + 1)
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        r.paint(g); g.dispose()
        out = f"out/spike_{name}.png"
        ImageIO.write(img, "png", File(out)); print("wrote", out)
    except Exception as e:
        print(name, "FAILED", e); traceback.print_exc()
