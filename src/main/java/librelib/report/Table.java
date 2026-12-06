package librelib.report;

import java.util.ArrayList;
import java.util.List;

/** A titled table of strings, printable as aligned text, Markdown or CSV. */
public record Table(String title, List<String> headers, List<List<String>> rows) {

    public Table {
        headers = List.copyOf(headers);
        rows = rows.stream().map(r -> r.stream().map(c -> c == null ? "" : c).toList()).toList();
    }

    /** Plain text with aligned columns; the title is underlined. */
    public String text() {
        int[] width = new int[headers.size()];
        for (int i = 0; i < width.length; i++) {
            width[i] = headers.get(i).length();
            for (List<String> r : rows) {
                width[i] = Math.max(width[i], oneLine(r.get(i)).length());
            }
        }
        StringBuilder sb = new StringBuilder();
        if (title != null) {
            sb.append(title).append('\n').append("=".repeat(title.length())).append('\n');
        }
        line(sb, headers, width);
        List<String> rule = new ArrayList<>();
        for (int w : width) {
            rule.add("-".repeat(w));
        }
        line(sb, rule, width);
        for (List<String> r : rows) {
            line(sb, r.stream().map(Table::oneLine).toList(), width);
        }
        return sb.toString();
    }

    private static void line(StringBuilder sb, List<String> cells, int[] width) {
        StringBuilder l = new StringBuilder();
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) {
                l.append("  ");
            }
            String c = cells.get(i);
            l.append(c).append(" ".repeat(width[i] - c.length()));
        }
        sb.append(l.toString().stripTrailing()).append('\n');
    }

    /** GitHub-flavoured Markdown; the title becomes a heading. */
    public String markdown() {
        StringBuilder sb = new StringBuilder();
        if (title != null) {
            sb.append("### ").append(title).append("\n\n");
        }
        sb.append(mdRow(headers));
        List<String> rule = new ArrayList<>();
        for (int i = 0; i < headers.size(); i++) {
            rule.add("---");
        }
        sb.append(mdRow(rule));
        for (List<String> r : rows) {
            sb.append(mdRow(r));
        }
        return sb.toString();
    }

    private static String mdRow(List<String> cells) {
        StringBuilder sb = new StringBuilder("|");
        for (String c : cells) {
            sb.append(' ').append(oneLine(c).replace("|", "\\|")).append(" |");
        }
        return sb.append('\n').toString();
    }

    /** RFC 4180 CSV with a header row; no title. */
    public String csv() {
        StringBuilder sb = new StringBuilder();
        sb.append(csvRow(headers));
        for (List<String> r : rows) {
            sb.append(csvRow(r));
        }
        return sb.toString();
    }

    private static String csvRow(List<String> cells) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            String c = cells.get(i);
            if (c.contains(",") || c.contains("\"") || c.contains("\n") || c.contains("\r")) {
                sb.append('"').append(c.replace("\"", "\"\"")).append('"');
            } else {
                sb.append(c);
            }
        }
        return sb.append("\r\n").toString();
    }

    private static String oneLine(String s) {
        return s.replace("\r\n", " ").replace('\n', ' ').replace('\r', ' ');
    }
}
