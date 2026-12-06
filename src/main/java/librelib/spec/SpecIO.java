package librelib.spec;

import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.exc.UnrecognizedPropertyException;
import tools.jackson.dataformat.yaml.YAMLMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Reads specs from YAML (or JSON, which is valid YAML). Field names are snake_case; unknown fields and duplicate keys
 * are errors; a single value is accepted where a list is expected ({@code after: start}).
 */
public final class SpecIO {

    /** Hints for top-level sections that later milestones add. */
    /** Top-level fields of a later milestone, with a hint (none at the moment). */
    private static final Map<String, String> NOT_YET = Map.of();

    private static final YAMLMapper MAPPER = YAMLMapper.builder()
            .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.ACCEPT_SINGLE_VALUE_AS_ARRAY)
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .build();

    private SpecIO() {}

    public static ProjectSpec read(Path file) throws SpecException, IOException {
        return parse(Files.readString(file, StandardCharsets.UTF_8));
    }

    public static ProjectSpec parse(String text) throws SpecException {
        return parse(text, ProjectSpec.class, "the spec");
    }

    /** Reads a change set for {@code apply} (M5). */
    public static ChangeSet readChanges(Path file) throws SpecException, IOException {
        return parseChanges(Files.readString(file, StandardCharsets.UTF_8));
    }

    public static ChangeSet parseChanges(String text) throws SpecException {
        return parse(text, ChangeSet.class, "the change set");
    }

    private static <T> T parse(String text, Class<T> type, String what) throws SpecException {
        if (text.isBlank()) {
            throw new SpecException("", what + " is empty");
        }
        try {
            T spec = MAPPER.readValue(text, type);
            if (spec == null) {
                throw new SpecException("", what + " is empty");
            }
            return spec;
        } catch (UnrecognizedPropertyException e) {
            String path = path(e.getPath().subList(0, Math.max(0, e.getPath().size() - 1)));
            String name = e.getPropertyName();
            String hint = path.isEmpty() ? NOT_YET.get(name) : null;
            String known = e.getKnownPropertyIds() == null ? "" : e.getKnownPropertyIds().stream()
                    .map(String::valueOf).sorted().collect(Collectors.joining(", "));
            throw new SpecException(path, "unknown field '" + name + "'"
                    + (hint != null ? ": " + hint : known.isEmpty() ? "" : " (allowed: " + known + ")"));
        } catch (JacksonException e) {
            String message = e.getOriginalMessage();
            int nl = message.indexOf('\n');
            if (nl > 0) {
                message = message.substring(0, nl);
            }
            String where = e.getLocation() == null || e.getLocation().getLineNr() < 1
                    ? "" : " (line " + e.getLocation().getLineNr() + ")";
            throw new SpecException(path(e.getPath()), simplify(message) + where);
        }
    }

    /** {@code tasks[3].children[0].duration}. */
    static String path(List<JacksonException.Reference> refs) {
        StringBuilder sb = new StringBuilder();
        for (JacksonException.Reference r : refs) {
            if (r.getPropertyName() != null) {
                if (!sb.isEmpty()) {
                    sb.append('.');
                }
                sb.append(r.getPropertyName());
            } else if (r.getIndex() >= 0) {
                sb.append('[').append(r.getIndex()).append(']');
            }
        }
        return sb.toString();
    }

    /** Turns Jackson's type names into words a spec author understands. */
    private static String simplify(String message) {
        return message
                .replaceAll(" (token `JsonToken.w+`)", "")
                .replace("Cannot deserialize value of type ", "expected ")
                .replace(" from Array value", ", got a list")
                .replace(" from Object value", ", got a map")
                .replace("`java.lang.String`", "text")
                .replace("`java.lang.Double`", "a number")
                .replace("`java.lang.Boolean`", "true/false")
                .replace("`java.util.List<java.lang.String>`", "a list")
                .replaceAll("`librelib\\.spec\\.(\\w+)(Spec|Change)`", "a $1 entry")
                .replaceAll("`java\\.util\\.\\w+(<[^`]*>)?`", "a list or map");
    }
}
