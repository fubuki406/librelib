package librelib.boot;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ProjectLibreLocatorTest {

    @TempDir
    Path tmp;

    private static Path touch(Path p) throws IOException {
        Files.createDirectories(p.getParent());
        return Files.writeString(p, "x");
    }

    private static ProjectLibreLocator.Environment env(String os, Map<String, String> vars, Path home) {
        // Linux system locations resolve under an empty fake root, so a real /opt/projectlibre is ignored.
        return new ProjectLibreLocator.Environment(os, vars, home.toString(), home.resolve("fake-root"));
    }

    @Test
    void explicitJarIsUsedAsIs() throws IOException {
        Path jar = touch(tmp.resolve("custom-name.jar"));
        var r = ProjectLibreLocator.locate(jar.toString(), env("Linux", Map.of(), tmp));
        assertThat(r.found()).get().extracting(ProjectLibreLocator.Found::jar).isEqualTo(jar.toAbsolutePath());
        assertThat(r.found().get().source()).isEqualTo("explicit path");
    }

    @Test
    void explicitDirectoryIsSearchedLikeAWindowsInstall() throws IOException {
        Path jar = touch(tmp.resolve("ProjectLibre/app/projectlibre-1.9.8.jar"));
        touch(tmp.resolve("ProjectLibre/runtime/lib/modules.jar"));
        var r = ProjectLibreLocator.locate(tmp.resolve("ProjectLibre").toString(), env("Windows 11", Map.of(), tmp));
        assertThat(r.found()).get().extracting(ProjectLibreLocator.Found::jar).isEqualTo(jar);
        assertThat(r.found().get().versionFromName()).contains("1.9.8");
    }

    @Test
    void newestVersionWins() throws IOException {
        touch(tmp.resolve("a/projectlibre-1.9.8.jar"));
        Path newer = touch(tmp.resolve("b/projectlibre-1.10.0.jar"));
        assertThat(ProjectLibreLocator.findJar(tmp)).contains(newer);
    }

    @Test
    void brokenExplicitPathDoesNotFallBack() throws IOException {
        Path install = tmp.resolve("pf/ProjectLibre");
        touch(install.resolve("app/projectlibre-1.9.8.jar"));
        var vars = Map.of("ProgramFiles", tmp.resolve("pf").toString());
        var r = ProjectLibreLocator.locate(tmp.resolve("missing").toString(), env("Windows 11", vars, tmp));
        assertThat(r.found()).isEmpty();
        assertThat(r.tried()).singleElement().asString().contains("does not exist");
    }

    @Test
    void envOverrideComesBeforeKnownLocations() throws IOException {
        touch(tmp.resolve("pf/ProjectLibre/app/projectlibre-1.9.8.jar"));
        Path other = touch(tmp.resolve("other/projectlibre-1.9.7.jar"));
        var vars = Map.of("ProgramFiles", tmp.resolve("pf").toString(),
                ProjectLibreLocator.ENV_HOME, tmp.resolve("other").toString());
        var r = ProjectLibreLocator.locate(null, env("Windows 11", vars, tmp));
        assertThat(r.found()).get().extracting(ProjectLibreLocator.Found::jar).isEqualTo(other);
    }

    @Test
    void windowsKnownLocationFromProgramFiles() throws IOException {
        Path jar = touch(tmp.resolve("pf/ProjectLibre/app/projectlibre-1.9.8.jar"));
        var vars = Map.of("ProgramFiles", tmp.resolve("pf").toString());
        var r = ProjectLibreLocator.locate(null, env("Windows 11", vars, tmp));
        assertThat(r.found()).get().extracting(ProjectLibreLocator.Found::jar).isEqualTo(jar);
        assertThat(r.found().get().source()).isEqualTo("known location");
    }

    @Test
    void linuxHomeDirectoryGlob() throws IOException {
        Path jar = touch(tmp.resolve("projectlibre-1.9.8/projectlibre-1.9.8.jar"));
        var r = ProjectLibreLocator.locate(null, env("Linux", Map.of("PATH", ""), tmp));
        assertThat(r.found()).get().extracting(ProjectLibreLocator.Found::jar).isEqualTo(jar);
    }

    @Test
    void linuxDebLayoutUnderOpt() throws IOException {
        Path jar = touch(tmp.resolve("fake-root/opt/projectlibre/lib/app/projectlibre-1.9.8.jar"));
        touch(tmp.resolve("fake-root/opt/projectlibre/lib/runtime/lib/jrt-fs.jar"));
        touch(tmp.resolve("fake-root/opt/projectlibre/bin/ProjectLibre"));
        List<Path> known = ProjectLibreLocator.knownLocations(env("Linux", Map.of(), tmp));
        assertThat(known).containsExactly(tmp.resolve("fake-root/opt/projectlibre"));
        var r = ProjectLibreLocator.locate(null, env("Linux", Map.of("PATH", ""), tmp));
        assertThat(r.found()).get().extracting(ProjectLibreLocator.Found::jar).isEqualTo(jar);
    }

    @Test
    void launcherOnPathInBinDirectory() throws IOException {
        Path home = tmp.resolve("pl");
        Path launcher = touch(home.resolve("bin/ProjectLibre"));
        Path jar = touch(home.resolve("lib/app/projectlibre-1.9.8.jar"));
        Map<String, String> vars = new HashMap<>();
        vars.put("PATH", launcher.getParent().toString());
        var r = ProjectLibreLocator.locate(null, env("Linux", vars, tmp.resolve("nohome")));
        assertThat(r.found()).get().extracting(ProjectLibreLocator.Found::jar).isEqualTo(jar);
        assertThat(r.found().get().source()).startsWith("launcher on PATH");
    }

    @Test
    void nothingFoundListsWhatWasTried() {
        var vars = Map.of("ProgramFiles", tmp.resolve("nope").toString(), "PATH", "");
        var r = ProjectLibreLocator.locate(null, env("Windows 11", vars, tmp));
        assertThat(r.found()).isEmpty();
        assertThat(r.tried()).anySatisfy(t -> assertThat(t).contains("nope"));
    }
}
