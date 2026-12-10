package com.multivendor.marketplace.catalog.imports;

import java.util.ArrayList;
import java.util.List;

/**
 * A small RFC 4180 CSV reader: comma separated, fields optionally in double quotes (a doubled quote inside is one
 * quote; quoted fields may hold commas and line breaks), CRLF or LF line ends, a UTF-8 byte-order mark ignored.
 * Blank lines are skipped.
 */
public final class Csv {

    private Csv() {
    }

    public static final class MalformedCsvException extends RuntimeException {
        private final int line;

        MalformedCsvException(int line, String message) {
            super(message);
            this.line = line;
        }

        public int line() {
            return line;
        }
    }

    /** A record and the file line it starts on (1-based). */
    public record Row(int line, List<String> fields) {
    }

    public static List<Row> parse(String text) {
        String s = text.startsWith("﻿") ? text.substring(1) : text;
        List<Row> rows = new ArrayList<>();
        List<String> fields = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        boolean wasQuoted = false;
        int line = 1;
        int rowLine = 1;
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < s.length() && s.charAt(i + 1) == '"') {
                        field.append('"');
                        i += 2;
                        continue;
                    }
                    quoted = false;
                } else {
                    if (c == '\n') {
                        line++;
                    }
                    field.append(c);
                }
                i++;
                continue;
            }
            switch (c) {
                case '"' -> {
                    if (field.length() > 0 || wasQuoted) {
                        throw new MalformedCsvException(line, "a quote may only start a field");
                    }
                    quoted = true;
                    wasQuoted = true;
                }
                case ',' -> {
                    fields.add(field.toString());
                    field.setLength(0);
                    wasQuoted = false;
                }
                case '\r' -> {
                    // ignored; the \n that follows ends the row
                }
                case '\n' -> {
                    fields.add(field.toString());
                    addRow(rows, rowLine, fields);
                    fields = new ArrayList<>();
                    field.setLength(0);
                    wasQuoted = false;
                    line++;
                    rowLine = line;
                }
                default -> {
                    if (wasQuoted) {
                        throw new MalformedCsvException(line, "text after a closing quote");
                    }
                    field.append(c);
                }
            }
            i++;
        }
        if (quoted) {
            throw new MalformedCsvException(rowLine, "a quoted field is not closed");
        }
        if (field.length() > 0 || !fields.isEmpty() || wasQuoted) {
            fields.add(field.toString());
            addRow(rows, rowLine, fields);
        }
        return rows;
    }

    private static void addRow(List<Row> rows, int line, List<String> fields) {
        boolean blank = fields.stream().allMatch(String::isBlank);
        if (!blank) {
            rows.add(new Row(line, List.copyOf(fields)));
        }
    }

    /** Quotes a value for writing when it needs it. */
    public static String quote(String value) {
        if (value.contains(",") || value.contains("\"") || value.contains("\n") || value.contains("\r")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }
}
