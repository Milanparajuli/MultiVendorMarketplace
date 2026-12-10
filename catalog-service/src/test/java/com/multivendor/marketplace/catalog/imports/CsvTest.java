package com.multivendor.marketplace.catalog.imports;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CsvTest {

    @Test
    void readsQuotedFieldsCommasLineBreaksAndBlankLines() {
        var rows = Csv.parse("﻿a,b,c\r\n\"x, y\",\"say \"\"hi\"\"\",\"two\nlines\"\r\n\r\n,last,\n");
        assertThat(rows).hasSize(3);
        assertThat(rows.get(1).fields()).containsExactly("x, y", "say \"hi\"", "two\nlines");
        assertThat(rows.get(2).line()).isEqualTo(5);
        assertThat(rows.get(2).fields()).containsExactly("", "last", "");
    }

    @Test
    void lastRowWithoutNewlineAndEmptyQuotedField() {
        assertThat(Csv.parse("a,\"\"").getFirst().fields()).isEqualTo(List.of("a", ""));
    }

    @Test
    void rejectsBrokenQuoting() {
        assertThatThrownBy(() -> Csv.parse("a,\"open\nnever closed")).isInstanceOf(Csv.MalformedCsvException.class);
        assertThatThrownBy(() -> Csv.parse("a,\"x\"y")).isInstanceOf(Csv.MalformedCsvException.class);
        assertThatThrownBy(() -> Csv.parse("a,x\"y\"")).isInstanceOf(Csv.MalformedCsvException.class);
    }

    @Test
    void quotesOnlyWhenNeeded() {
        assertThat(Csv.quote("plain")).isEqualTo("plain");
        assertThat(Csv.quote("a,\"b\"")).isEqualTo("\"a,\"\"b\"\"\"");
    }
}
