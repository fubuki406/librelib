package librelib.testing;

import librelib.report.Json;
import librelib.report.Snapshot;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Golden snapshot files in {@code src/test/resources/expected/<name>.json}. After an intended change, regenerate
 * them with {@code ./gradlew test -PupdateSnapshots} and review the diff.
 */
public final class Snapshots {

    /** Set by build.gradle.kts when {@code -PupdateSnapshots} is given. */
    public static final String UPDATE_PROPERTY = "librelib.updateSnapshots";

    private Snapshots() {}

    public static void assertMatches(String name, Snapshot actual) throws IOException {
        Path expected = Path.of("src/test/resources/expected", name + ".json");
        String json = Json.write(actual).replace("\r\n", "\n") + "\n";
        if (Boolean.getBoolean(UPDATE_PROPERTY)) {
            Files.createDirectories(expected.getParent());
            Files.writeString(expected, json, StandardCharsets.UTF_8);
            return;
        }
        assertThat(expected).as("missing golden snapshot; create it with ./gradlew test -PupdateSnapshots").exists();
        String want = Files.readString(expected, StandardCharsets.UTF_8).replace("\r\n", "\n");
        assertThat(json).as("snapshot " + expected + " (regenerate with -PupdateSnapshots if the change is intended)")
                .isEqualTo(want);
    }
}
