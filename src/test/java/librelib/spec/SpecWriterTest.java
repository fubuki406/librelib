package librelib.spec;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** The YAML {@code dump} writes reads back as the same spec. */
class SpecWriterTest {

    @Test
    void examplesRoundTrip() throws Exception {
        List<Path> examples;
        try (Stream<Path> files = Files.list(Path.of("examples"))) {
            examples = files.filter(p -> p.toString().endsWith(".yaml") && !p.toString().endsWith("_changes.yaml"))
                    .sorted().toList();
        }
        for (Path f : examples) {
            ProjectSpec spec = SpecIO.read(f);
            String yaml = SpecWriter.write(spec, List.of());
            assertThat(SpecIO.parse(yaml)).as(f + "\n" + yaml).isEqualTo(spec);
        }
    }

    @Test
    void valuesYamlWouldMisreadAreQuoted() throws Exception {
        ProjectSpec spec = SpecIO.parse("""
                project: {name: "yes", manager: "null", start: 2026-10-06T08:00, notes: "a: b # c\\nsecond line"}
                calendar: {hours_per_day: 7.5}
                resources:
                  - {key: "1.5", name: "#3", standard_rate: 550/h, cost_per_use: 240000}
                tasks:
                  - {key: on, name: "- dash", duration: "5d?"}
                  - {name: "#2", duration: 1d, after: ["on"], predecessors: [], assign: ["#3 50%"]}
                  - {name: "08:00", duration: 2d, predecessors: ["#2 SS+1d"]}
                """);
        String yaml = SpecWriter.write(spec, List.of("header line", "", "after a blank"));
        assertThat(yaml).startsWith("# header line\n#\n# after a blank\n\n");
        assertThat(yaml).contains("hours_per_day: 7.5", "cost_per_use: 240000\n").doesNotContain("240000.0");
        assertThat(yaml).doesNotContain(": []", "null\n", "children");
        assertThat(SpecIO.parse(yaml)).isEqualTo(spec);
    }
}
