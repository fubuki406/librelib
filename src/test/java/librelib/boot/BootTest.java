package librelib.boot;

import org.junit.jupiter.api.Test;

import java.util.Locale;
import java.util.TimeZone;

import static org.assertj.core.api.Assertions.assertThat;

class BootTest {

    @Test
    void optionValueSupportsBothSyntaxes() {
        assertThat(Main.optionValue(new String[] {"doctor", "--projectlibre", "/x"}, "--projectlibre")).isEqualTo("/x");
        assertThat(Main.optionValue(new String[] {"--projectlibre=C:\\P L"}, "--projectlibre")).isEqualTo("C:\\P L");
        assertThat(Main.optionValue(new String[] {"doctor"}, "--projectlibre")).isNull();
        assertThat(Main.hasFlag(new String[] {"info", "--verbose"}, "--verbose")).isTrue();
    }

    @Test
    void childFirstOnlyForNonBootLibrelibClasses() {
        assertThat(LibrelibClassLoader.isChildFirst("librelib.engine.PodSession")).isTrue();
        assertThat(LibrelibClassLoader.isChildFirst("librelib.cli.LibrelibCommand")).isTrue();
        assertThat(LibrelibClassLoader.isChildFirst("librelib.boot.Bootstrap")).isFalse();
        assertThat(LibrelibClassLoader.isChildFirst("com.projectlibre1.pm.task.Project")).isFalse();
        assertThat(LibrelibClassLoader.isChildFirst("picocli.CommandLine")).isFalse();
    }

    @Test
    void runtimeSetupEnforcesMandatorySettings() {
        TimeZone tz = TimeZone.getDefault();
        Locale locale = Locale.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Kyiv"));
            Locale.setDefault(Locale.of("uk", "UA"));
            assertThat(RuntimeSetup.problems()).hasSize(2);
            RuntimeSetup.apply();
            assertThat(RuntimeSetup.problems()).isEmpty();
        } finally {
            TimeZone.setDefault(tz);
            Locale.setDefault(locale);
            RuntimeSetup.apply();
        }
    }
}
