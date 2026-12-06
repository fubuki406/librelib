package librelib.boot;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.MalformedURLException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Entry point. Has no ProjectLibre imports: it applies the runtime settings, locates ProjectLibre, puts its
 * jar into a child class loader and starts the real CLI ({@code librelib.cli.LibrelibCommand}) there.
 */
public final class Main {

    static final String CLI_CLASS = "librelib.cli.LibrelibCommand";
    public static final String OPT_PROJECTLIBRE = "--projectlibre";
    public static final String OPT_VERBOSE = "--verbose";

    private Main() {}

    public static void main(String[] args) {
        System.exit(run(args));
    }

    public static int run(String[] args) {
        RuntimeSetup.apply();
        ConsoleStreams console = ConsoleStreams.install(hasFlag(args, OPT_VERBOSE));
        try {
            ProjectLibreLocator.Result location = ProjectLibreLocator.locate(optionValue(args, OPT_PROJECTLIBRE));
            Bootstrap.init(location, console);

            List<URL> urls = new ArrayList<>();
            urls.add(ownCodeSource());
            if (location.found().isPresent()) {
                urls.add(location.found().get().jar().toUri().toURL());
            }
            ClassLoader loader = new LibrelibClassLoader(urls.toArray(URL[]::new), Main.class.getClassLoader());
            Thread.currentThread().setContextClassLoader(loader);

            Class<?> cli = Class.forName(CLI_CLASS, true, loader);
            Method execute = cli.getMethod("execute", String[].class);
            return (Integer) execute.invoke(null, (Object) args);
        } catch (InvocationTargetException e) {
            console.err().println("librelib: internal error: " + e.getCause());
            e.getCause().printStackTrace(console.err());
            return 2;
        } catch (ReflectiveOperationException | MalformedURLException | URISyntaxException | RuntimeException e) {
            console.err().println("librelib: failed to start: " + e);
            e.printStackTrace(console.err());
            return 2;
        } finally {
            console.out().flush();
            console.err().flush();
        }
    }

    /** The jar or classes directory librelib was loaded from. */
    private static URL ownCodeSource() throws URISyntaxException, MalformedURLException {
        URL location = Main.class.getProtectionDomain().getCodeSource().getLocation();
        return Path.of(location.toURI()).toUri().toURL();
    }

    /** Pre-parses {@code --opt value} or {@code --opt=value} (picocli parses the same options again later). */
    static String optionValue(String[] args, String name) {
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals(name) && i + 1 < args.length) {
                return args[i + 1];
            }
            if (args[i].startsWith(name + "=")) {
                return args[i].substring(name.length() + 1);
            }
        }
        return null;
    }

    static boolean hasFlag(String[] args, String name) {
        for (String a : args) {
            if (a.equals(name)) {
                return true;
            }
        }
        return false;
    }
}
