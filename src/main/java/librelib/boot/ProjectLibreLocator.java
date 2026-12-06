package librelib.boot;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Finds the installed ProjectLibre jar on Windows and Linux.
 *
 * <p>Order: explicit path ({@code --projectlibre} / {@code -PprojectlibreJar}) → env
 * {@value #ENV_HOME} → known install locations → the {@code projectlibre} launcher on {@code PATH}.
 * Each source may name a jar or a directory that contains one.
 *
 * <p>Plain JDK only (no ProjectLibre or third-party imports): this class is also compiled into
 * {@code buildSrc} so that the Gradle build discovers the same jar as the CLI.
 */
public final class ProjectLibreLocator {

    public static final String ENV_HOME = "LIBRELIB_PROJECTLIBRE_HOME";

    /** {@code projectlibre.jar} or {@code projectlibre-1.9.8.jar}; group 1 = version (may be null). */
    private static final Pattern JAR_NAME =
            Pattern.compile("projectlibre(?:-(\\d+(?:\\.\\d+)*))?\\.jar", Pattern.CASE_INSENSITIVE);

    private static final int SEARCH_DEPTH = 4;

    private static final List<String> LAUNCHER_NAMES =
            List.of("projectlibre", "ProjectLibre", "projectlibre.sh", "ProjectLibre.exe", "projectlibre.bat");

    /** A located jar and a human-readable description of how it was found. */
    public record Found(Path jar, String source) {
        /** Version from the file name, e.g. {@code 1.9.8}, or empty. */
        public Optional<String> versionFromName() {
            return versionOf(jar);
        }
    }

    /** Lookup result: the jar if found, plus every place that was tried (for diagnostics). */
    public record Result(Optional<Found> found, List<String> tried) {}

    /**
     * The environment the lookup runs in; injectable for tests. {@code linuxRoot} is the directory the
     * Linux system locations ({@code /opt}, {@code /usr/share}, …) are resolved against: {@code /} in real use.
     */
    public record Environment(String osName, Map<String, String> env, String userHome, Path linuxRoot) {
        public static Environment current() {
            return new Environment(System.getProperty("os.name", ""), System.getenv(),
                    System.getProperty("user.home", ""), Path.of("/"));
        }

        boolean isWindows() {
            return osName.toLowerCase(Locale.ROOT).startsWith("windows");
        }
    }

    private ProjectLibreLocator() {}

    public static Result locate(String explicit) {
        return locate(explicit, Environment.current());
    }

    public static Result locate(String explicit, Environment environment) {
        List<String> tried = new ArrayList<>();

        if (explicit != null && !explicit.isBlank()) {
            Optional<Found> f = tryCandidate(explicit, "explicit path", tried);
            // An explicit path that does not work is an error, not a reason to guess.
            return new Result(f, tried);
        }

        String envHome = environment.env().get(ENV_HOME);
        if (envHome != null && !envHome.isBlank()) {
            Optional<Found> f = tryCandidate(envHome, "env " + ENV_HOME, tried);
            return new Result(f, tried);
        }

        for (Path dir : knownLocations(environment)) {
            Optional<Found> f = tryPath(dir, "known location", tried);
            if (f.isPresent()) {
                return new Result(f, tried);
            }
        }

        for (Path launcher : launchersOnPath(environment)) {
            Path real;
            try {
                real = launcher.toRealPath();
            } catch (IOException e) {
                real = launcher;
            }
            Path dir = real.getParent();
            // Launchers live in <home>/bin or <home>; the jar is below <home>.
            Path home = dir.getParent() != null && dir.getFileName() != null
                    && dir.getFileName().toString().equalsIgnoreCase("bin") ? dir.getParent() : dir;
            Optional<Found> f = tryPath(home, "launcher on PATH (" + launcher + ")", tried);
            if (f.isPresent()) {
                return new Result(f, tried);
            }
        }
        return new Result(Optional.empty(), tried);
    }

    /** Install locations to probe, in order, for the given OS. Globs like {@code /opt/projectlibre*} are expanded. */
    public static List<Path> knownLocations(Environment environment) {
        List<Path> result = new ArrayList<>();
        Map<String, String> env = environment.env();
        if (environment.isWindows()) {
            for (String var : List.of("ProgramFiles", "ProgramW6432", "ProgramFiles(x86)")) {
                String base = env.get(var);
                if (base != null && !base.isBlank()) {
                    addIfAbsent(result, safePath(base, "ProjectLibre"));
                }
            }
            String local = env.get("LOCALAPPDATA");
            if (local != null && !local.isBlank()) {
                addIfAbsent(result, safePath(local, "Programs", "ProjectLibre"));
                addIfAbsent(result, safePath(local, "ProjectLibre"));
            }
        } else {
            // The official .deb installs /opt/projectlibre/lib/app/projectlibre-<version>.jar
            // (launcher /opt/projectlibre/bin/ProjectLibre, not on PATH); verified with 1.9.8.
            for (String parent : List.of("opt", "usr/share", "usr/lib", "usr/local", "usr/local/share")) {
                result.addAll(expandPrefix(environment.linuxRoot().resolve(parent), "projectlibre"));
            }
            if (environment.userHome() != null && !environment.userHome().isBlank()) {
                result.addAll(expandPrefix(Path.of(environment.userHome()), "projectlibre"));
            }
        }
        result.removeIf(p -> p == null);
        return result;
    }

    /** Finds the best ProjectLibre jar in a jar path or a directory tree; empty if there is none. */
    public static Optional<Path> findJar(Path dirOrJar) {
        if (Files.isRegularFile(dirOrJar)) {
            // A jar named explicitly is accepted whatever its file name.
            return dirOrJar.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar")
                    ? Optional.of(dirOrJar.toAbsolutePath().normalize()) : Optional.empty();
        }
        if (!Files.isDirectory(dirOrJar)) {
            return Optional.empty();
        }
        try (Stream<Path> s = Files.find(dirOrJar, SEARCH_DEPTH,
                (p, attrs) -> attrs.isRegularFile() && JAR_NAME.matcher(p.getFileName().toString()).matches())) {
            return s.max(Comparator.comparing(ProjectLibreLocator::versionKey))
                    .map(p -> p.toAbsolutePath().normalize());
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    static Optional<String> versionOf(Path jar) {
        Matcher m = JAR_NAME.matcher(jar.getFileName().toString());
        return m.matches() && m.group(1) != null ? Optional.of(m.group(1)) : Optional.empty();
    }

    /** Sortable key: zero-padded version parts, so 1.10.0 sorts after 1.9.8. */
    private static String versionKey(Path jar) {
        StringBuilder sb = new StringBuilder();
        for (String part : versionOf(jar).orElse("0").split("\\.")) {
            sb.append(String.format("%08d.", Integer.parseInt(part)));
        }
        return sb.toString();
    }

    private static Optional<Found> tryCandidate(String raw, String source, List<String> tried) {
        Path p = safePath(raw);
        if (p == null) {
            tried.add(source + ": " + raw + " (invalid path)");
            return Optional.empty();
        }
        return tryPath(p, source, tried);
    }

    private static Optional<Found> tryPath(Path p, String source, List<String> tried) {
        Optional<Path> jar = findJar(p);
        if (jar.isPresent()) {
            tried.add(source + ": " + p + " -> " + jar.get());
            return Optional.of(new Found(jar.get(), source));
        }
        tried.add(source + ": " + p + (Files.exists(p) ? " (no projectlibre*.jar inside)" : " (does not exist)"));
        return Optional.empty();
    }

    private static List<Path> launchersOnPath(Environment environment) {
        String path = environment.env().get("PATH");
        if (path == null) {
            path = environment.env().get("Path");
        }
        List<Path> result = new ArrayList<>();
        if (path == null) {
            return result;
        }
        // PATH entries are paths of the host OS, so split with the host's separator.
        for (String entry : path.split(Pattern.quote(File.pathSeparator))) {
            if (entry.isBlank()) {
                continue;
            }
            for (String name : LAUNCHER_NAMES) {
                Path candidate = safePath(entry.trim(), name);
                if (candidate != null && Files.isRegularFile(candidate)) {
                    addIfAbsent(result, candidate);
                }
            }
        }
        return result;
    }

    /** Children of {@code parent} whose name starts with {@code prefix} (case-insensitive), sorted. */
    private static List<Path> expandPrefix(Path parent, String prefix) {
        List<Path> result = new ArrayList<>();
        if (!Files.isDirectory(parent)) {
            return result;
        }
        try (Stream<Path> s = Files.list(parent)) {
            s.filter(Files::isDirectory)
                    .filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).startsWith(prefix))
                    .sorted()
                    .forEach(result::add);
        } catch (IOException | RuntimeException e) {
            // unreadable directory: nothing to add
        }
        return result;
    }

    private static Path safePath(String first, String... more) {
        try {
            return Path.of(first, more);
        } catch (InvalidPathException e) {
            return null;
        }
    }

    private static void addIfAbsent(List<Path> list, Path p) {
        if (p != null && !list.contains(p)) {
            list.add(p);
        }
    }
}
