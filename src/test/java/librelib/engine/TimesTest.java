package librelib.engine;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class TimesTest {

    @Test
    void wallClockIsStoredAsGmtMillis() {
        LocalDateTime t = LocalDateTime.of(2026, 10, 6, 8, 0);
        assertThat(Times.toMillis(t)).isEqualTo(1_791_273_600_000L);
        assertThat(Times.fromMillis(Times.toMillis(t))).isEqualTo(t);
        assertThat(Times.format(Times.toMillis(t))).isEqualTo("2026-10-06 08:00");
    }

    @Test
    void daysStartAtMidnightGmt() {
        assertThat(Times.toMillis(LocalDate.of(2026, 10, 14)) % 86_400_000L).isZero();
    }
}
