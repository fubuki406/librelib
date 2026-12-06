package librelib.spec;

import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.util.List;

import static librelib.spec.Syntax.LinkType.FF;
import static librelib.spec.Syntax.LinkType.FS;
import static librelib.spec.Syntax.LinkType.SS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SyntaxTest {

    @Test
    void durations() throws Exception {
        assertThat(Syntax.duration("2d").toProjectLibre()).isEqualTo("2d");
        assertThat(Syntax.duration("4.75d").toProjectLibre()).isEqualTo("4.75d");
        assertThat(Syntax.duration(" 5D? ").toProjectLibre()).isEqualTo("5d?");
        assertThat(Syntax.duration("5d?").estimated()).isTrue();
        assertThat(Syntax.duration("16h").unit()).isEqualTo(Syntax.Unit.HOURS);
        assertThat(Syntax.duration("30min").toProjectLibre()).isEqualTo("30min");
        assertThat(Syntax.duration("1w").unit()).isEqualTo(Syntax.Unit.WEEKS);
        assertThat(Syntax.duration("1mo").unit()).isEqualTo(Syntax.Unit.MONTHS);
        assertThat(Syntax.duration("3").toProjectLibre()).isEqualTo("3d");
        assertThat(Syntax.duration("0d").isZero()).isTrue();
        for (String bad : List.of("-1d", "abc", "1y", "2ed", "", "1.d", "1e3d", "200000d")) {
            assertThatThrownBy(() -> Syntax.duration(bad)).as(bad).isInstanceOf(Syntax.SyntaxException.class);
        }
    }

    @Test
    void dates() throws Exception {
        assertThat(Syntax.dateTime("2026-10-06T08:30", Syntax.DEFAULT_START))
                .isEqualTo(LocalDateTime.of(2026, 10, 6, 8, 30));
        assertThat(Syntax.dateTime("2026-10-06 09:00", Syntax.DEFAULT_START))
                .isEqualTo(LocalDateTime.of(2026, 10, 6, 9, 0));
        assertThat(Syntax.dateTime("2026-10-06", Syntax.DEFAULT_START)).isEqualTo(LocalDateTime.of(2026, 10, 6, 8, 0));
        assertThatThrownBy(() -> Syntax.dateTime("06.10.2026", Syntax.DEFAULT_START))
                .hasMessageContaining("YYYY-MM-DD");
        assertThatThrownBy(() -> Syntax.date("2026-02-30")).hasMessageContaining("bad date");
    }

    @Test
    void workingHours() throws Exception {
        assertThat(Syntax.hours(List.of("08:00-12:00", "13:00-17:00"))).extracting(Object::toString)
                .containsExactly("08:00-12:00", "13:00-17:00");
        assertThat(Syntax.hours(List.of("00:00-24:00")).get(0).endMinute()).isEqualTo(1440);
        assertThat(Syntax.hours(List.of("8:00 - 12:00")).get(0).startMinute()).isEqualTo(480);
        assertThatThrownBy(() -> Syntax.hours(List.of("12:00-08:00"))).hasMessageContaining("end before");
        assertThatThrownBy(() -> Syntax.hours(List.of("13:00-17:00", "08:00-12:00"))).hasMessageContaining("order");
        assertThatThrownBy(() -> Syntax.hours(List.of("08:00-12:30", "12:00-13:00"))).hasMessageContaining("overlap");
        assertThatThrownBy(() -> Syntax.hours(List.of("24:30-25:00"))).hasMessageContaining("bad time");
        assertThatThrownBy(() -> Syntax.hours(List.of("8-12"))).hasMessageContaining("HH:MM-HH:MM");
        assertThatThrownBy(() -> Syntax.hours(List.of("01:00-02:00", "03:00-04:00", "05:00-06:00", "07:00-08:00",
                "09:00-10:00", "11:00-12:00"))).hasMessageContaining("at most 5");
        assertThat(Syntax.isOff(List.of())).isTrue();
        assertThat(Syntax.isOff(List.of("OFF"))).isTrue();
        assertThat(Syntax.isOff(List.of("08:00-12:00"))).isFalse();
    }

    @Test
    void weekDays() throws Exception {
        assertThat(Syntax.days("sat")).containsExactly(DayOfWeek.SATURDAY);
        assertThat(Syntax.days("mon-fri")).hasSize(5).doesNotContain(DayOfWeek.SATURDAY);
        assertThat(Syntax.days("Mon, wed")).containsExactly(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY);
        assertThatThrownBy(() -> Syntax.days("fri-mon")).hasMessageContaining("order");
        assertThatThrownBy(() -> Syntax.days("saturday")).hasMessageContaining("bad week day");
        assertThat(Syntax.dayKey(DayOfWeek.SUNDAY)).isEqualTo("sun");
    }

    @Test
    void links() throws Exception {
        assertThat(Syntax.link("req")).isEqualTo(new Syntax.Link("req", FS, null));
        assertThat(Syntax.link("req SS+2d")).isEqualTo(new Syntax.Link("req", SS, "+2d"));
        assertThat(Syntax.link("req SS +2d")).isEqualTo(new Syntax.Link("req", SS, "+2d"));
        assertThat(Syntax.link("params fs-1d")).isEqualTo(new Syntax.Link("params", FS, "-1d"));
        assertThat(Syntax.link("spec FF")).isEqualTo(new Syntax.Link("spec", FF, null));
        assertThat(Syntax.link("req +1.5d")).isEqualTo(new Syntax.Link("req", FS, "+1.5d"));
        assertThat(Syntax.link("Збір і аналіз вимог SS+2d")).isEqualTo(new Syntax.Link("Збір і аналіз вимог", SS, "+2d"));
        assertThat(Syntax.link("Збір і аналіз вимог")).isEqualTo(new Syntax.Link("Збір і аналіз вимог", FS, null));
        assertThat(Syntax.link("#3SS+2d")).isEqualTo(new Syntax.Link("#3", SS, "+2d"));
        assertThat(Syntax.link("#12")).isEqualTo(new Syntax.Link("#12", FS, null));
        assertThat(Syntax.link("req SS+50%")).isEqualTo(new Syntax.Link("req", SS, "+50%"));
        assertThat(Syntax.link("req SF-4h")).isEqualTo(new Syntax.Link("req", Syntax.LinkType.SF, "-4h"));
        assertThat(Syntax.link("#2FS+1w")).isEqualTo(new Syntax.Link("#2", FS, "+1w"));
        assertThatThrownBy(() -> Syntax.link("req SS+2x")).hasMessageContaining("bad predecessor");
        assertThatThrownBy(() -> Syntax.link("req +")).hasMessageContaining("bad predecessor");
        assertThatThrownBy(() -> Syntax.link("req SS+50%%")).hasMessageContaining("bad predecessor");
        assertThatThrownBy(() -> Syntax.link(" ")).hasMessageContaining("empty");

        assertThat(new Syntax.Link("a", FS, null).toProjectLibre(3)).isEqualTo("3");
        assertThat(new Syntax.Link("a", FS, "-1d").toProjectLibre(3)).isEqualTo("3FS-1d");
        assertThat(new Syntax.Link("a", SS, "+2d").toProjectLibre(9)).isEqualTo("9SS+2d");
        assertThat(new Syntax.Link("a", FF, null).toProjectLibre(14)).isEqualTo("14FF");
        assertThat(new Syntax.Link("a", SS, "+50%").toProjectLibre(2)).isEqualTo("2SS+50%");
    }

    @Test
    void keys() {
        assertThat(Syntax.isValidKey("req")).isTrue();
        assertThat(Syntax.isValidKey("m1.2_x-y")).isTrue();
        assertThat(Syntax.isValidKey("вимоги")).isTrue();
        assertThat(Syntax.isValidKey("two words")).isFalse();
        assertThat(Syntax.isValidKey("#3")).isFalse();
        assertThat(Syntax.isValidKey("")).isFalse();
    }

    // ---------------------------------------------------------------- M4

    @Test
    void rates() throws Exception {
        assertThat(Syntax.rate("550/h", false).toProjectLibre()).isEqualTo("550/h");
        assertThat(Syntax.rate("550", false).toProjectLibre()).isEqualTo("550/h"); // never per millisecond
        assertThat(Syntax.rate(" 4400 / D ", false).toProjectLibre()).isEqualTo("4400/d");
        assertThat(Syntax.rate("12.5/min", false).toProjectLibre()).isEqualTo("12.5/min");
        assertThat(Syntax.rate("90000/mo", false).toProjectLibre()).isEqualTo("90000/mo");
        assertThat(Syntax.rate("120", true).toProjectLibre()).isEqualTo("120");
        assertThatThrownBy(() -> Syntax.rate("120/h", true)).hasMessageContaining("price per unit");
        assertThatThrownBy(() -> Syntax.rate("$550", false)).hasMessageContaining("bad rate");
        assertThatThrownBy(() -> Syntax.rate("-1/h", false)).hasMessageContaining("bad rate");
        assertThatThrownBy(() -> Syntax.rate("1e13", false)).hasMessageContaining("bad rate");
        assertThatThrownBy(() -> Syntax.rate("2000000000000", false)).hasMessageContaining("too large");
    }

    @Test
    void unitsAndAssignments() throws Exception {
        assertThat(Syntax.percent("50%")).isEqualTo(0.5);
        assertThat(Syntax.percent("250 %")).isEqualTo(2.5);
        assertThatThrownBy(() -> Syntax.percent("50")).hasMessageContaining("expected a percentage");
        assertThatThrownBy(() -> Syntax.percent("0%")).hasMessageContaining("greater than 0%");

        assertThat(Syntax.assignmentParts("ba")).isEqualTo(new Syntax.Assignment("ba", null, false));
        assertThat(Syntax.assignmentParts("ba 50%")).isEqualTo(new Syntax.Assignment("ba", 50.0, true));
        assertThat(Syntax.assignmentParts("Інженер IoT (шлюз) 25 %"))
                .isEqualTo(new Syntax.Assignment("Інженер IoT (шлюз)", 25.0, true));
        assertThat(Syntax.assignmentParts("kit 2")).isEqualTo(new Syntax.Assignment("kit", 2.0, false));
        assertThat(Syntax.assignmentParts("#3 1.5")).isEqualTo(new Syntax.Assignment("#3", 1.5, false));

        assertThat(Syntax.assignmentUnits(Syntax.assignmentParts("ba"), false)).isEqualTo(1);
        assertThat(Syntax.assignmentUnits(Syntax.assignmentParts("ba 50%"), false)).isEqualTo(0.5);
        assertThat(Syntax.assignmentUnits(Syntax.assignmentParts("kit"), true)).isEqualTo(1);
        assertThat(Syntax.assignmentUnits(Syntax.assignmentParts("kit 2"), true)).isEqualTo(2);
        assertThatThrownBy(() -> Syntax.assignmentUnits(Syntax.assignmentParts("ba 50"), false))
                .hasMessageContaining("in percent");
        assertThatThrownBy(() -> Syntax.assignmentUnits(Syntax.assignmentParts("kit 2%"), true))
                .hasMessageContaining("by quantity");
    }

    @Test
    void resourceRefsPreferTheWholeText() {
        ResourceRefs refs = new ResourceRefs(List.of(
                new ResourceSpec("s", "Сервер", null, null, null, null, null, null, null, null, null, null, null, null),
                new ResourceSpec(null, "Сервер 2", null, null, null, null, null, null, null, null, null, null, null,
                        null)));
        assertThat(refs.resolveAssignment("Сервер 2").entry().row()).isEqualTo(2);
        assertThat(refs.resolveAssignment("Сервер 2").parts().amount()).isNull();
        assertThat(refs.resolveAssignment("s 2").entry().row()).isEqualTo(1);
        assertThat(refs.resolveAssignment("s 2").parts().amount()).isEqualTo(2.0);
        assertThat(refs.resolveAssignment("#2").entry().spec().name()).isEqualTo("Сервер 2");
        assertThat(refs.resolveAssignment("x 5").error()).contains("unknown resource \"x\"");
    }

    @Test
    void options() throws Exception {
        assertThat(Syntax.resourceType("Material")).isEqualTo("Material");
        assertThat(Syntax.accrual("prorated")).isEqualTo("Prorated");
        assertThat(Syntax.taskType("fixed_duration")).isEqualTo("Fixed Duration");
        assertThat(Syntax.taskType("Fixed Work")).isEqualTo("Fixed Work");
        assertThatThrownBy(() -> Syntax.taskType("fixed")).hasMessageContaining("use one of fixed_units");
    }
}
