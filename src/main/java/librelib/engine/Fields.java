package librelib.engine;

import com.projectlibre1.configuration.FieldDictionary;
import com.projectlibre1.field.Field;
import com.projectlibre1.field.FieldParseException;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Access to ProjectLibre's field API: the same text parsing and formatting the GUI spreadsheet uses
 * (docs/decisions.md D5). Ids are given without the {@code Field.} prefix, e.g. {@code duration},
 * {@code predecessors}, {@code standardRate}.
 */
public final class Fields {

    private static final Map<String, Field> CACHE = new ConcurrentHashMap<>();

    private Fields() {}

    /** The ProjectLibre field {@code Field.<id>}. */
    public static Field field(String id) {
        String key = id.startsWith("Field.") ? id : "Field." + id;
        return CACHE.computeIfAbsent(key, k -> {
            Field f = FieldDictionary.getInstance().getFieldFromId(k);
            if (f == null) {
                throw new IllegalArgumentException("Unknown ProjectLibre field: " + k);
            }
            return f;
        });
    }

    /** Sets a value the way typing it into the GUI cell would, e.g. {@code set(task, "duration", "4.75d")}. */
    public static void set(Object target, String id, String text) throws EngineException {
        try {
            field(id).setText(target, text, null);
        } catch (FieldParseException e) {
            throw new EngineException("cannot set " + id + " to \"" + text + "\": " + e.getMessage(), e);
        }
    }

    /** The value as the GUI would display it (en_US); empty string for null. */
    public static String text(Object target, String id) {
        String s = field(id).getText(target, null);
        return s == null ? "" : s;
    }

    /** The raw value (a {@code Date}, {@code Long}, {@code Double}, {@code Boolean}, … depending on the field). */
    public static Object value(Object target, String id) {
        return field(id).getValue(target, null);
    }

    /** A date field as millis, or null when the field is empty (e.g. no baseline). */
    public static Long date(Object target, String id) {
        Object v = value(target, id);
        long ms;
        if (v instanceof java.util.Date d) {
            ms = d.getTime();
        } else if (v instanceof Number n) {
            ms = n.longValue();
        } else {
            return null;
        }
        // ProjectLibre uses 0 and Long.MAX_VALUE as "no date"
        return ms == 0 || ms == Long.MAX_VALUE || ms == Long.MIN_VALUE ? null : ms;
    }

    /** A numeric field (cost, …); 0 for empty. */
    public static double number(Object target, String id) {
        Object v = value(target, id);
        if (v instanceof Number n) {
            return n.doubleValue();
        }
        return 0;
    }

    /** A boolean field; false for empty. */
    public static boolean bool(Object target, String id) {
        return Boolean.TRUE.equals(value(target, id));
    }
}
