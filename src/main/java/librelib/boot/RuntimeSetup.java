package librelib.boot;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Mandatory runtime settings (docs/decisions.md D4): headless AWT, default time zone UTC, default locale
 * en_US. ProjectLibre keeps all times as GMT-based millis and parses/formats text with the default locale,
 * so these settings are what make results machine-independent.
 *
 * <p>The launcher passes the same values as {@code -D} options; {@link #apply()} enforces them in code too,
 * so library use (tests, other front-ends) is safe. Call it before any AWT or ProjectLibre class loads.
 */
public final class RuntimeSetup {

    public static final Locale LOCALE = Locale.US;
    public static final String TIME_ZONE = "UTC";

    private RuntimeSetup() {}

    public static void apply() {
        System.setProperty("java.awt.headless", "true");
        System.setProperty("user.timezone", TIME_ZONE);
        TimeZone.setDefault(TimeZone.getTimeZone(TIME_ZONE));
        System.setProperty("user.language", LOCALE.getLanguage());
        System.setProperty("user.country", LOCALE.getCountry());
        Locale.setDefault(LOCALE);
        for (Locale.Category c : Locale.Category.values()) {
            Locale.setDefault(c, LOCALE);
        }
    }

    /** Settings that differ from the mandatory values; empty when everything is in place. */
    public static List<String> problems() {
        List<String> problems = new ArrayList<>();
        if (!"true".equals(System.getProperty("java.awt.headless"))) {
            problems.add("java.awt.headless is not true");
        }
        if (!TIME_ZONE.equals(TimeZone.getDefault().getID())) {
            problems.add("default time zone is " + TimeZone.getDefault().getID() + ", expected " + TIME_ZONE);
        }
        if (!LOCALE.equals(Locale.getDefault()) || !LOCALE.equals(Locale.getDefault(Locale.Category.FORMAT))) {
            problems.add("default locale is " + Locale.getDefault() + ", expected " + LOCALE);
        }
        return problems;
    }
}
