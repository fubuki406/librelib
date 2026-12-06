package librelib.spec;

import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.dataformat.yaml.YAMLMapper;

import java.io.IOException;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** {@code librelib schema} (M8, D62): complete, valid, and every example and test spec passes it. */
class SchemaExporterTest {

    private static final YAMLMapper YAML = YAMLMapper.builder().build();

    private static Schema schema(SchemaExporter.Kind kind) {
        return SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
                .getSchema(SchemaExporter.json(kind));
    }

    private static List<Error> errors(SchemaExporter.Kind kind, String yaml) {
        JsonNode node = YAML.readTree(yaml);
        return schema(kind).validate(node);
    }

    @Test
    void everyFieldHasADescriptionAndNoDescriptionIsStale() {
        Set<String> used = new HashSet<>();
        List<String> missing = new ArrayList<>();
        for (Class<?> record : SchemaExporter.records()) {
            for (RecordComponent c : record.getRecordComponents()) {
                String name = SchemaExporter.snake(c.getName());
                String specific = record.getSimpleName() + "." + name;
                if (SchemaExporter.FIELDS.containsKey(specific)) {
                    used.add(specific);
                } else if (SchemaExporter.FIELDS.containsKey(name)) {
                    used.add(name);
                } else {
                    missing.add(specific);
                }
            }
        }
        assertThat(missing).as("record components without a description in SchemaExporter.FIELDS").isEmpty();
        assertThat(SchemaExporter.FIELDS.keySet()).as("descriptions no record component uses")
                .allMatch(used::contains);
    }

    @Test
    void schemaListsTheSpecFields() {
        String spec = SchemaExporter.json(SchemaExporter.Kind.SPEC);
        assertThat(spec).contains("\"$schema\" : \"https://json-schema.org/draft/2020-12/schema\"",
                "\"hours_per_day\"", "\"effort_driven\"", "\"#/$defs/TaskSpec\"", "\"must_start_on\"");
        String changes = SchemaExporter.json(SchemaExporter.Kind.CHANGES);
        assertThat(changes).contains("\"insert_before\"", "\"percent_complete\"", "\"update_project\"",
                "\"#/$defs/TaskChange\"");
        assertThat(changes).doesNotContain("\"#/$defs/TaskSpec\"");
    }

    static Stream<Path> specFiles() throws IOException {
        List<Path> out = new ArrayList<>();
        for (Path dir : List.of(Path.of("examples"), Path.of("src/test/resources/specs"),
                Path.of("src/test/resources/changes"))) {
            try (Stream<Path> s = Files.list(dir)) {
                s.filter(p -> p.toString().endsWith(".yaml")).sorted().forEach(out::add);
            }
        }
        assertThat(out).hasSizeGreaterThan(15);
        return out.stream();
    }

    @ParameterizedTest
    @MethodSource("specFiles")
    void everyExampleAndTestSpecPassesTheSchema(Path file) throws IOException {
        boolean changes = file.getFileName().toString().endsWith("_changes.yaml")
                || file.getParent().getFileName().toString().equals("changes");
        String text = Files.readString(file, StandardCharsets.UTF_8);
        assertThat(errors(changes ? SchemaExporter.Kind.CHANGES : SchemaExporter.Kind.SPEC, text))
                .as(file + " against the " + (changes ? "change set" : "spec") + " schema").isEmpty();
    }

    @Test
    void badSpecsFail() {
        SchemaExporter.Kind spec = SchemaExporter.Kind.SPEC;
        String ok = "project: {name: P, start: 2026-10-06}\ntasks:\n  - {name: A, duration: 2d}\n";
        assertThat(errors(spec, ok)).isEmpty();
        assertThat(errors(spec, "tasks: [{name: A}]")).as("no project").isNotEmpty();
        assertThat(errors(spec, "project: {name: P}")).as("no start").isNotEmpty();
        assertThat(errors(spec, ok.replace("2d", "2x"))).as("bad duration").isNotEmpty();
        assertThat(errors(spec, ok.replace("{name: A,", "{nmae: A,"))).as("misspelt field").isNotEmpty();
        assertThat(errors(spec, ok + "resources: [{name: R, type: robot}]")).as("bad enum").isNotEmpty();
        assertThat(errors(spec, ok.replace("duration: 2d", "duration: 2d, after: start"))).as("one ref").isEmpty();
        assertThat(errors(spec, "project: {name: P, start: 2026-10-06}\ncalendar: {week: {sat: 08:00-12:00, "
                + "sun: off, mon-fri: [\"08:00-12:00\", \"13:00-17:00\"]}}\n")).as("week").isEmpty();
        assertThat(errors(spec, "project: {name: P, start: 2026-10-06}\ncalendar: {week: {sunday: off}}\n"))
                .as("bad day key").isNotEmpty();
    }

    @Test
    void badChangeSetsFail() {
        SchemaExporter.Kind changes = SchemaExporter.Kind.CHANGES;
        assertThat(errors(changes, "tasks: [{ref: a, percent_complete: 50}]")).isEmpty();
        assertThat(errors(changes, "baseline: save")).isEmpty();
        assertThat(errors(changes, "baseline: {action: clear, tasks: [a]}")).isEmpty();
        assertThat(errors(changes, "baseline: keep")).isNotEmpty();
        assertThat(errors(changes, "tasks: [{duration: 2d}]")).as("a new task needs a name").isNotEmpty();
        assertThat(errors(changes, "steps: [{baseline: save}, {tasks: [{ref: a, pause: 1d}]}]")).isEmpty();
        assertThat(errors(changes, "update_project: {complete_through: 2026-10-12T08:00}")).as("a day")
                .isNotEmpty();
    }
}
