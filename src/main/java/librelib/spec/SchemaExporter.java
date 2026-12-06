package librelib.spec;

import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * JSON Schema (draft 2020-12) of the spec ({@code build}) and of change sets ({@code apply}), for
 * {@code librelib schema} (M8, D62). The structure comes from the spec records by reflection, so it always lists
 * exactly the fields {@link SpecIO} accepts; descriptions and value patterns come from {@link #FIELDS}, which a test
 * keeps complete. The schema describes the canonical form ({@code fixed_units}, {@code must_start_on}); librelib also
 * reads the GUI's names and other spellings, and checks everything again with path-based messages.
 */
public final class SchemaExporter {

    /** Which document the schema describes. */
    public enum Kind {
        /** a whole plan for {@code librelib build} */
        SPEC(ProjectSpec.class, "librelib spec",
                "A whole ProjectLibre plan for `librelib build SPEC -o OUT.pod`: project, calendars, resources, "
                        + "tasks, then optional `steps` (change sets applied to the built plan)."),
        /** a change set for {@code librelib apply} */
        CHANGES(ChangeSet.class, "librelib change set",
                "Changes to an existing .pod for `librelib apply FILE.pod CHANGES.yaml`. Entries with `ref` change "
                        + "(or with `remove: true` delete) an item; entries without `ref` create one.");

        final Class<? extends Record> root;
        final String title;
        final String description;

        Kind(Class<? extends Record> root, String title, String description) {
            this.root = root;
            this.title = title;
            this.description = description;
        }
    }

    private SchemaExporter() {}

    // ---------------------------------------------------------------- value shapes

    private static final String NUM = "\\s*\\d+(\\.\\d+)?\\s*";

    private static Map<String, Object> string() {
        return obj("type", "string");
    }

    private static Map<String, Object> stringOrNumber() {
        return obj("type", List.of("string", "number"));
    }

    private static Map<String, Object> pattern(Map<String, Object> base, String regex) {
        base.put("pattern", regex);
        return base;
    }

    /**
     * One of fixed words, read as librelib reads them: any case, a space or hyphen for {@code _}, surrounding blanks
     * ignored. A pattern of character classes (ECMA-262 has no case-insensitive flag inside a pattern); the canonical
     * words are the {@code examples}. {@code aliases} are accepted too but not suggested.
     */
    static Map<String, Object> enumOf(List<String> canonical, String... aliases) {
        List<String> words = new ArrayList<>(canonical);
        words.addAll(List.of(aliases));
        StringBuilder sb = new StringBuilder("^\\s*(");
        for (int i = 0; i < words.size(); i++) {
            if (i > 0) {
                sb.append('|');
            }
            for (char ch : words.get(i).toCharArray()) {
                if (ch == '_' || ch == ' ' || ch == '-') {
                    sb.append("[ _-]");
                } else if (Character.isLetter(ch)) {
                    sb.append('[').append(Character.toLowerCase(ch)).append(Character.toUpperCase(ch)).append(']');
                } else {
                    sb.append(ch);
                }
            }
        }
        sb.append(")\\s*$");
        return obj("type", "string", "pattern", sb.toString(), "examples", canonical);
    }

    private static Map<String, Object> enumOf(String... canonical) {
        return enumOf(List.of(canonical));
    }

    private static Map<String, Object> duration() {
        return pattern(stringOrNumber(), "^" + NUM + "(min|h|d|w|mo)?\\s*\\??\\s*$");
    }

    private static Map<String, Object> dateTime() {
        return pattern(string(), "^\\s*\\d{4}-\\d{2}-\\d{2}([T ]\\d{2}:\\d{2}(:\\d{2})?)?\\s*$");
    }

    private static Map<String, Object> date() {
        return pattern(string(), "^\\s*\\d{4}-\\d{2}-\\d{2}\\s*$");
    }

    private static Map<String, Object> key() {
        return pattern(string(), "^[\\p{L}\\p{N}_.\\-]+$");
    }

    private static Map<String, Object> rate() {
        return pattern(stringOrNumber(), "^" + NUM + "(/\\s*(min|h|d|w|mo))?\\s*$");
    }

    private static Map<String, Object> percent() {
        return pattern(stringOrNumber(), "^" + NUM + "%?\\s*$");
    }

    /** One range of working hours ({@code 08:00-12:00}), or {@code off}. */
    private static Map<String, Object> hourRange() {
        return pattern(string(), "^\\s*(off|\\d{1,2}:\\d{2}\\s*-\\s*\\d{1,2}:\\d{2})\\s*$");
    }

    /** Working hours of a day: a list of {@code HH:MM-HH:MM}, {@code []} or {@code off}. */
    private static Map<String, Object> hours() {
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("description", "working hours: [\"08:00-12:00\", \"13:00-17:00\"] (at most 5 ranges); [] or off = a "
                + "non-working day");
        h.putAll(list(hourRange()));
        return h;
    }

    /** What a field is and how its value looks. */
    private record Field(String description, Map<String, Object> value) {
        Field(String description) {
            this(description, null);
        }
    }

    private static Field f(String description) {
        return new Field(description);
    }

    private static Field f(String description, Map<String, Object> value) {
        return new Field(description, value);
    }

    /**
     * Descriptions by {@code Record.component} (most specific) or {@code component}. Every component of every spec
     * record must be found here ({@code SchemaExporterTest}).
     */
    static final Map<String, Field> FIELDS = new LinkedHashMap<>();

    static {
        String ref = "a key, an exact unique name or #row";
        // project
        FIELDS.put("ProjectSpec.project", f("project information (required)"));
        FIELDS.put("ProjectSpec.calendar", f("calendar options and the project's base calendar"));
        FIELDS.put("ProjectSpec.calendars", f("new named base calendars (Change Working Calendar > New…)"));
        FIELDS.put("ProjectSpec.resources", f("the resource sheet, in row order"));
        FIELDS.put("ProjectSpec.tasks", f("tasks in outline order; `children` makes a summary task"));
        FIELDS.put("ProjectSpec.steps", f("change sets applied to the built plan one after another (Save Baseline, "
                + "progress, …); each is checked against the project the steps before it left"));
        FIELDS.put("ProjectInfoSpec.name", f("project name (required)"));
        FIELDS.put("ProjectInfoSpec.start", f("project start (required); a date alone means 08:00. Scheduling is "
                + "forward from the start", dateTime()));
        FIELDS.put("ProjectChange.name", f("new project name"));
        FIELDS.put("ProjectChange.start", f("new project start; a date alone means 08:00", dateTime()));
        FIELDS.put("manager", f("project manager"));
        FIELDS.put("notes", f("notes (free text)"));
        // calendars
        FIELDS.put("CalendarSpec.name", f("the project's base calendar: Standard (default), 24 Hours, Night Shift or "
                + "a name from `calendars`. In a change set: switch the project to that calendar"));
        FIELDS.put("hours_per_day", f("what 1d means in hours (default 8; saved in the file)", obj("type", "number")));
        FIELDS.put("hours_per_week", f("what 1w means in hours (default 40)", obj("type", "number")));
        FIELDS.put("days_per_month", f("what 1mo means in days (default 20)", obj("type", "number")));
        FIELDS.put("week", f("week-day working hours: keys mon … sun, ranges (mon-fri) or lists (mon,wed); values "
                + "working hours, [] or off"));
        FIELDS.put("exceptions", f("days that differ from the week: holidays, short days, ranges"));
        FIELDS.put("BaseCalendarSpec.name", f("calendar name (required); built-in names cannot be used. In a change "
                + "set an existing calendar of the file with this name is edited"));
        FIELDS.put("copy_of", f("the calendar this one starts as a copy of (default Standard)"));
        FIELDS.put("date", f("first day (required)", date()));
        FIELDS.put("CalendarExceptionSpec.to", f("last day of a range, inclusive", date()));
        FIELDS.put("CalendarExceptionSpec.hours", f("working hours on those days (a short day): "
                + "[\"08:00-12:00\", \"13:00-16:00\"]", hourRange()));
        FIELDS.put("working", f("false = non-working (a holiday); true with `hours` = working"));
        FIELDS.put("reset", f("change sets only: remove the exception, the days follow the week again (\"Use "
                + "default\"); takes no hours or working"));
        // resources
        FIELDS.put("key", f("stable identifier for refs and later change sets (stored in Text30); one word",
                key()));
        FIELDS.put("ResourceSpec.name", f("resource name (required)"));
        FIELDS.put("ResourceChange.name", f("resource name (required for a new resource)"));
        FIELDS.put("ResourceSpec.type", f("work (default) or material", enumOf("work", "material")));
        FIELDS.put("initials", f("initials (default: the first letter of the name)"));
        FIELDS.put("group", f("resource group"));
        FIELDS.put("email", f("e-mail address"));
        FIELDS.put("material_label", f("material resources only: the unit label (шт., компл., kg)"));
        FIELDS.put("max_units", f("work resources only: max units, 100% = full time (default 100%)", percent()));
        FIELDS.put("standard_rate", f("work: 550/h, 4400/d (a bare number is per hour); material: a price per "
                + "unit, without a time unit", rate()));
        FIELDS.put("overtime_rate", f("work resources only: overtime rate, as standard_rate", rate()));
        FIELDS.put("cost_per_use", f("cost per use (a material's is charged per unit)", obj("type", "number")));
        FIELDS.put("accrue_at", f("when the cost is incurred: prorated (default), start, end",
                enumOf("start", "end", "prorated")));
        FIELDS.put("ResourceSpec.calendar", f("the resource's base calendar (default: the project calendar)"));
        FIELDS.put("ResourceChange.calendar", f("the resource's base calendar"));
        FIELDS.put("ResourceChange.type", f("work or material", enumOf("work", "material")));
        // tasks
        FIELDS.put("TaskSpec.name", f("task name (required)"));
        FIELDS.put("TaskChange.name", f("task name (required for a new task)"));
        FIELDS.put("duration", f("2d, 4.75d, 16h, 30min, 1w, 1mo, 0d (milestone), 5d? (estimated); no unit = days. "
                + "Leaf tasks only; without one a new task gets 1 day?", duration()));
        FIELDS.put("estimated", f("marks the duration as estimated (as a trailing ?)", obj("type", "boolean")));
        FIELDS.put("milestone", f("true without a duration: a 0-day milestone; with a non-zero duration it sets "
                + "\"Mark task as milestone\"", obj("type", "boolean")));
        FIELDS.put("wbs", f("WBS code (ProjectLibre's WBS column is free text)"));
        FIELDS.put("after", f("finish-to-start predecessors without lag: refs (" + ref + "). In a change set this "
                + "replaces all links, [] clears them"));
        FIELDS.put("predecessors", f("links in full form: \"req SS+2d\", \"params FS-1d\", \"spec FF\", \"b SS+50%\", "
                + "\"#3\". In a change set this replaces all links"));
        FIELDS.put("add_predecessors", f("change sets: links (full form) added to the existing ones"));
        FIELDS.put("remove_predecessors", f("change sets: refs of predecessors whose links are removed"));
        FIELDS.put("assign", f("resource assignments: \"pm\" (100%), \"ba 50%\" (work units), \"kit 2\" (material "
                + "quantity); refs are resource keys, exact names or #row. As in the Assign Resources dialog, all "
                + "at once and the duration is kept. In a change set this replaces the list"));
        FIELDS.put("add_assign", f("change sets: assignments added to the existing ones"));
        FIELDS.put("remove_assign", f("change sets: refs of resources whose assignments are removed"));
        FIELDS.put("TaskSpec.type", f("task type", enumOf("fixed_units", "fixed_duration", "fixed_work")));
        FIELDS.put("TaskChange.type", f("task type", enumOf("fixed_units", "fixed_duration", "fixed_work")));
        FIELDS.put("effort_driven", f("effort driven (default true)", obj("type", "boolean")));
        FIELDS.put("fixed_cost", f("a fixed cost on top of the resources' costs", obj("type", "number")));
        FIELDS.put("fixed_cost_accrual", f("when the fixed cost is incurred: end (default), start, prorated",
                enumOf("start", "end", "prorated")));
        FIELDS.put("constraint", f("scheduling constraint, leaf tasks only: {type: must_start_on, date: "
                + "2026-10-23T08:00}"));
        FIELDS.put("deadline", f("a deadline (kept at the end of that day)", dateTime()));
        FIELDS.put("children", f("sub-tasks; a task with children is a summary task (no duration, milestone, "
                + "assignments)"));
        FIELDS.put("ConstraintSpec.type", f("constraint type (required); also accepted: mso, mfo, snet, snlt, fnet, "
                + "fnlt and the GUI names (Must Start On)", enumOf(Syntax.CONSTRAINT_TYPES, "mso", "mfo", "snet",
                "snlt", "fnet", "fnlt")));
        FIELDS.put("ConstraintSpec.date", f("required except for asap/alap; a date alone = 08:00 for start types, "
                + "17:00 for finish types", dateTime()));
        // change-set entries
        FIELDS.put("ref", f("the item to change: " + ref + " (the row before the change set). Without ref the "
                + "entry creates a new item"));
        FIELDS.put("remove", f("true (and nothing else) deletes the item: a task with its sub-tasks, links and "
                + "assignments; a resource with its assignments", obj("type", "boolean")));
        FIELDS.put("parent", f("put the task (new or moved) last under this summary task; not inside children"));
        FIELDS.put("insert_before", f("put the task (new or moved) right before this task, as its sibling"));
        FIELDS.put("insert_after", f("put the task (new or moved) right after this task, as its sibling"));
        FIELDS.put("percent_complete", f("progress 0 … 100 (50 or 50%); milestones 0 or 100; on a summary task "
                + "passed to its sub-tasks", percent()));
        FIELDS.put("actual_start", f("actual start", dateTime()));
        FIELDS.put("actual_finish", f("actual finish: the task becomes 100% complete", dateTime()));
        FIELDS.put("pause", f("split the remaining work of a task in progress this much later (1d), from where the "
                + "work stopped", duration()));
        FIELDS.put("resume", f("the same as pause, given as the date the remaining work resumes", dateTime()));
        FIELDS.put("ChangeSet.project", f("project information to change"));
        FIELDS.put("ChangeSet.calendar", f("the project calendar: options, week, exceptions; `name` switches to "
                + "another calendar"));
        FIELDS.put("ChangeSet.calendars", f("edit a file calendar by name, or add one (copy_of)"));
        FIELDS.put("ChangeSet.resources", f("resource entries: ref (+ remove: true) changes or deletes, no ref creates"));
        FIELDS.put("ChangeSet.tasks", f("task entries in order: ref (+ remove: true) changes, moves or deletes, no ref "
                + "creates"));
        FIELDS.put("ChangeSet.baseline", f("save | clear the baseline for the whole project, or {action, tasks} for "
                + "selected tasks (each with its sub-tasks); applied after the plan edits"));
        FIELDS.put("ChangeSet.update_project", f("Tools > Update Project: {complete_through: DAY, progress: "
                + "prorated|all_or_nothing, tasks} or {reschedule_after: DAY, tasks}; without tasks the whole project. "
                + "0-day milestones stay at 0% (give them percent_complete: 100)"));
        FIELDS.put("ChangeSet.steps", f("change sets applied one after another after this one (cannot be nested "
                + "inside a step)"));
        FIELDS.put("action", f("save or clear", enumOf("save", "clear")));
        FIELDS.put("tasks", f("task refs; a summary task means its sub-tasks"));
        FIELDS.put("complete_through", f("\"Update work as complete through\": that whole day", date()));
        FIELDS.put("progress", f("prorated (default) or all_or_nothing (0% or 100% only)",
                enumOf("prorated", "all_or_nothing")));
        FIELDS.put("reschedule_after", f("\"Reschedule remaining work after\": that day", date()));
    }

    // ---------------------------------------------------------------- generation

    /** The schema as an ordered map (JSON object). */
    public static Map<String, Object> schema(Kind kind) {
        Map<String, Map<String, Object>> defs = new LinkedHashMap<>();
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("$schema", "https://json-schema.org/draft/2020-12/schema");
        root.put("title", kind.title);
        root.put("description", kind.description + " Option words are matched in any case, with a space or hyphen "
                + "for _; the canonical words are listed as examples.");
        root.putAll(object(kind.root, defs));
        if (kind == Kind.SPEC) {
            root.put("required", List.of("project"));
        }
        if (!defs.isEmpty()) {
            root.put("$defs", defs);
        }
        return root;
    }

    /** The schema as pretty-printed JSON. */
    public static String json(Kind kind) {
        JsonMapper mapper = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();
        return mapper.writeValueAsString(schema(kind)) + System.lineSeparator();
    }

    /** The description of a record component, or null if {@link #FIELDS} has none. */
    static String description(Class<?> record, String component) {
        Field f = field(record, component);
        return f == null ? null : f.description();
    }

    private static Field field(Class<?> record, String component) {
        String name = snake(component);
        Field f = FIELDS.get(record.getSimpleName() + "." + name);
        return f != null ? f : FIELDS.get(name);
    }

    private static Map<String, Object> object(Class<?> record, Map<String, Map<String, Object>> defs) {
        Map<String, Object> props = new LinkedHashMap<>();
        for (RecordComponent c : record.getRecordComponents()) {
            Field f = field(record, c.getName());
            Map<String, Object> value;
            if (f == null || f.value() == null) {
                value = valueSchema(c.getGenericType(), defs);
            } else { // the field's value shape; for a list, the shape of one entry
                value = isList(c.getGenericType()) ? list(f.value()) : new LinkedHashMap<>(f.value());
            }
            Map<String, Object> p = new LinkedHashMap<>();
            if (f != null) {
                p.put("description", f.description());
            }
            p.putAll(value);
            props.put(snake(c.getName()), p);
        }
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("type", "object");
        o.put("properties", props);
        o.put("additionalProperties", false);
        List<String> required = required(record);
        if (!required.isEmpty()) {
            o.put("required", required);
        }
        if (record == TaskChange.class || record == ResourceChange.class) {
            // an entry without ref creates an item, which needs a name
            o.put("anyOf", List.of(obj("required", List.of("ref")), obj("required", List.of("name"))));
        }
        return o;
    }

    private static List<String> required(Class<?> record) {
        if (record == ProjectInfoSpec.class) return List.of("name", "start");
        if (record == TaskSpec.class || record == ResourceSpec.class || record == BaseCalendarSpec.class) {
            return List.of("name");
        }
        if (record == CalendarExceptionSpec.class) return List.of("date");
        if (record == ConstraintSpec.class) return List.of("type");
        return List.of();
    }

    private static boolean isList(Type t) {
        return t instanceof ParameterizedType p && p.getRawType() == List.class;
    }

    private static Map<String, Object> valueSchema(Type t, Map<String, Map<String, Object>> defs) {
        if (t instanceof ParameterizedType p) {
            Type[] args = p.getActualTypeArguments();
            if (p.getRawType() == List.class) {
                return list(valueSchema(args[0], defs));
            }
            if (p.getRawType() == Map.class) { // week: day keys → working hours
                return obj("type", "object",
                        "propertyNames", obj("pattern", "^\\s*(mon|tue|wed|thu|fri|sat|sun)(\\s*-\\s*(mon|tue|wed|"
                                + "thu|fri|sat|sun))?(\\s*,\\s*(mon|tue|wed|thu|fri|sat|sun)(\\s*-\\s*(mon|tue|wed|thu|"
                                + "fri|sat|sun))?)*\\s*$"),
                        "additionalProperties", hours());
            }
        }
        if (t == String.class) return string();
        if (t == Boolean.class || t == boolean.class) return obj("type", "boolean");
        if (t == Double.class || t == double.class || t == Integer.class || t == int.class) {
            return obj("type", "number");
        }
        if (t == BaselineSpec.class) { // baseline: save | {action, tasks}
            Map<String, Object> ref = ref(BaselineSpec.class, defs);
            return obj("anyOf", List.of(enumOf("save", "clear"), ref));
        }
        if (t instanceof Class<?> c && c.isRecord()) {
            return ref(c, defs);
        }
        throw new IllegalStateException("no schema for " + t);
    }

    private static Map<String, Object> ref(Class<?> record, Map<String, Map<String, Object>> defs) {
        String name = record.getSimpleName();
        if (!defs.containsKey(name)) {
            defs.put(name, new LinkedHashMap<>()); // placeholder against recursion (children, steps)
            defs.put(name, object(record, defs));
        }
        return obj("$ref", "#/$defs/" + name);
    }

    /** A list, where a single value is accepted too ({@code after: start}). */
    private static Map<String, Object> list(Map<String, Object> item) {
        return obj("anyOf", List.of(item, obj("type", "array", "items", item)));
    }

    static String snake(String camel) {
        return camel.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(java.util.Locale.ROOT);
    }

    private static Map<String, Object> obj(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    /** Every spec record reachable from the two roots (for the completeness test). */
    static List<Class<?>> records() {
        List<Class<?>> out = new ArrayList<>();
        collect(ProjectSpec.class, out);
        collect(ChangeSet.class, out);
        return out;
    }

    private static void collect(Class<?> c, List<Class<?>> out) {
        if (out.contains(c)) {
            return;
        }
        out.add(c);
        for (RecordComponent rc : c.getRecordComponents()) {
            Type t = rc.getGenericType();
            if (t instanceof ParameterizedType p) {
                for (Type a : p.getActualTypeArguments()) {
                    if (a instanceof Class<?> k && k.isRecord()) collect(k, out);
                }
            } else if (t instanceof Class<?> k && k.isRecord()) {
                collect(k, out);
            }
        }
    }
}
