package librelib.engine;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Pure formatting helpers of the extractor (no project needed). */
class ExtractorTest {

    @Test
    void ratesInSpecForm() {
        assertThat(Extractor.rate("$550.00/hour")).isEqualTo("550/h");
        assertThat(Extractor.rate("$4,400.50/day")).isEqualTo("4400.5/d");
        assertThat(Extractor.rate("₴90000.00/months")).isEqualTo("90000/mo");
        assertThat(Extractor.rate("$12.00/minute")).isEqualTo("12/min");
        assertThat(Extractor.rate("$120.00")).isEqualTo("120");
        assertThat(Extractor.rate("")).isNull();
    }

    @Test
    void optionsInSpecForm() {
        assertThat(Extractor.specForm("Fixed Duration")).isEqualTo("fixed_duration");
        assertThat(Extractor.specForm("Prorated")).isEqualTo("prorated");
        assertThat(Extractor.specForm(" ")).isNull();
    }
}
