package librelib.spec;

import com.fasterxml.jackson.annotation.JsonInclude;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.ser.std.StdSerializer;
import tools.jackson.dataformat.yaml.YAMLMapper;
import tools.jackson.dataformat.yaml.YAMLWriteFeature;

import java.util.List;

/**
 * Writes a spec as YAML in the form {@link SpecIO} reads (snake_case, absent and empty values left out), for
 * {@code librelib dump}.
 */
public final class SpecWriter {

    /** Whole numbers without a fraction: {@code 8}, {@code 240000}, but {@code 4.75}. */
    private static final class NumberSerializer extends StdSerializer<Double> {
        NumberSerializer() {
            super(Double.class);
        }

        @Override
        public void serialize(Double value, JsonGenerator gen, SerializationContext ctxt) {
            if (value == Math.rint(value) && Math.abs(value) < 1e15) {
                gen.writeNumber(value.longValue());
            } else {
                gen.writeNumber(value);
            }
        }
    }

    private static final YAMLMapper MAPPER = YAMLMapper.builder()
            .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
            .changeDefaultPropertyInclusion(i -> i.withValueInclusion(JsonInclude.Include.NON_EMPTY)
                    .withContentInclusion(JsonInclude.Include.NON_NULL))
            .disable(YAMLWriteFeature.WRITE_DOC_START_MARKER)
            .enable(YAMLWriteFeature.MINIMIZE_QUOTES)
            .disable(YAMLWriteFeature.SPLIT_LINES)
            .addModule(new SimpleModule("librelib-numbers").addSerializer(Double.class, new NumberSerializer()))
            .build();

    private SpecWriter() {}

    /** The spec as YAML, preceded by {@code header} lines as {@code #} comments. */
    public static String write(ProjectSpec spec, List<String> header) {
        StringBuilder sb = new StringBuilder();
        for (String line : header) {
            sb.append(line.isEmpty() ? "#" : "# " + line).append('\n');
        }
        if (!header.isEmpty()) {
            sb.append('\n');
        }
        sb.append(MAPPER.writeValueAsString(spec).replace("\r\n", "\n"));
        return sb.toString();
    }
}
