package librelib.report;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TableTest {

    private final Table table = new Table("Tasks", List.of("ID", "Name"),
            List.of(List.of("1", "Збір вимог"), List.of("12", "a|b, \"c\"\nd")));

    @Test
    void text() {
        assertThat(table.text()).isEqualTo("""
                Tasks
                =====
                ID  Name
                --  ----------
                1   Збір вимог
                12  a|b, "c" d
                """);
    }

    @Test
    void markdown() {
        assertThat(table.markdown()).isEqualTo("""
                ### Tasks

                | ID | Name |
                | --- | --- |
                | 1 | Збір вимог |
                | 12 | a\\|b, "c" d |
                """);
    }

    @Test
    void csv() {
        assertThat(table.csv()).isEqualTo("ID,Name\r\n1,Збір вимог\r\n12,\"a|b, \"\"c\"\"\nd\"\r\n");
    }

    @Test
    void nullCellsAreEmpty() {
        java.util.ArrayList<String> row = new java.util.ArrayList<>();
        row.add(null);
        row.add("x");
        assertThat(new Table(null, List.of("a", "b"), List.of(row)).csv()).isEqualTo("a,b\r\n,x\r\n");
    }
}
