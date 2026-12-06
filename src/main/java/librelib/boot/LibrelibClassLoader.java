package librelib.boot;

import java.net.URL;
import java.net.URLClassLoader;

/**
 * Child class loader that sees the ProjectLibre jar.
 *
 * <p>librelib's own classes outside {@code librelib.boot} reference ProjectLibre classes, so they must be
 * defined by a loader that can see the ProjectLibre jar. They are on the application class path too, so
 * this loader is <em>child-first</em> for them. Everything else (JDK, picocli, Jackson, {@code librelib.boot})
 * is parent-first, so the boot state in {@link Bootstrap} is shared between both loaders.
 */
final class LibrelibClassLoader extends URLClassLoader {

    static {
        registerAsParallelCapable();
    }

    LibrelibClassLoader(URL[] urls, ClassLoader parent) {
        super("librelib", urls, parent);
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        if (!isChildFirst(name)) {
            return super.loadClass(name, resolve);
        }
        synchronized (getClassLoadingLock(name)) {
            Class<?> c = findLoadedClass(name);
            if (c == null) {
                try {
                    c = findClass(name);
                } catch (ClassNotFoundException e) {
                    c = getParent().loadClass(name);
                }
            }
            if (resolve) {
                resolveClass(c);
            }
            return c;
        }
    }

    static boolean isChildFirst(String className) {
        return className.startsWith("librelib.") && !className.startsWith("librelib.boot.");
    }
}
