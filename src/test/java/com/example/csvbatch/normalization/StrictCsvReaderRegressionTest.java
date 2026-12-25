package com.example.csvbatch.normalization;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StrictCsvReaderRegressionTest {
    @org.junit.jupiter.api.io.TempDir
    Path temp;

    @Test
    void preservesEmbeddedCrInsideQuotedField() throws Exception {
        String input = "\"a\rb\",c\r\n";
        StrictCsvReader reader = new StrictCsvReader(new StringReader(input), ',', '"', 128);
        StringBuilder output = new StringBuilder();
        char[] buffer = new char[64];
        for (int count; (count = reader.read(buffer, 0, buffer.length)) != -1; ) {
            output.append(buffer, 0, count);
        }
        assertThat(output.toString()).isEqualTo(input);
    }

    @Test
    void leadingCrLfAndEmbeddedNewlineDoNotContaminateFollowingField() throws Exception {
        Path csv = temp.resolve("input.csv");
        Files.writeString(csv, "\r\n\r\n\"a\nb\",c,first\r\nd,e,second\r\n");
        var format = new com.example.csvbatch.blueprint.Blueprint.Input(
                "UTF-8", ",", "\"", "doubled-quote", false, null, true);
        try (BoundedCsv bounded = new BoundedCsv(csv, format,
                new com.example.csvbatch.AppProperties(false, temp, 2, 128, 8192, 1000, 100, 16, 10000, 30, 3, "business_record", java.util.Map.of("customerId", new com.example.csvbatch.AppProperties.Property("customer_id", 64))))) {
            assertThat(bounded.next()).containsExactly("a\nb", "c", "first");
            assertThat(bounded.next()).containsExactly("d", "e", "second");
        }
    }

    @Test
    void enforcesConfiguredMaximumColumnsAndReportsSourceRecord() throws Exception {
        Path csv = temp.resolve("too-wide.csv");
        Files.writeString(csv, "a,b,c\n1,2,3\n");
        assertThatThrownBy(() -> {
            try (BoundedCsv bounded = new BoundedCsv(csv, input(false), limits(2, 128, 8192))) {
                bounded.next();
                bounded.next();
            }
        }).hasMessageContaining("maximum is 2").hasMessageContaining("source record 1");
    }

    @Test
    void enforcesConfiguredMaximumFieldSizeAndReportsSourceRecord() throws Exception {
        Path csv = temp.resolve("too-long-field.csv");
        Files.writeString(csv, "abcd,x\n");
        assertThatThrownBy(() -> {
            try (BoundedCsv bounded = new BoundedCsv(csv, input(false), limits(10, 3, 8192))) {
                bounded.next();
            }
        }).hasMessageContaining("Field is too large").hasMessageContaining("source record 1");
    }

    @Test
    void enforcesRawLogicalRecordLimitAndReportsSourceRecord() throws Exception {
        Path csv = temp.resolve("too-large.csv");
        Files.writeString(csv, "a,b\n1,\"abcdefghijkl\"\n");
        assertThatThrownBy(() -> {
            try (BoundedCsv bounded = new BoundedCsv(csv, input(true), limits(10, 128, 10))) {
                bounded.next();
            }
        }).hasMessageContaining("CSV record exceeds configured raw character limit")
                .hasMessageContaining("source record 2");
    }

    @Test
    void fastCsvKeepsTheEstablishedRecordsForBomMultilineAndEscapedQuotes() throws Exception {
        Path csv = temp.resolve("compatibility.csv");
        Files.writeString(csv, "\uFEFFid,name\n1,\"line one\nline two\"\n2,\"say \"\"hi\"\"\"\n");
        try (BoundedCsv bounded = new BoundedCsv(csv, input(true), limits(10, 128, 8192))) {
            assertThat(bounded.next()).containsExactly("id", "name");
            assertThat(bounded.next()).containsExactly("1", "line one\nline two");
            assertThat(bounded.next()).containsExactly("2", "say \"hi\"");
            assertThat(bounded.next()).isNull();
        }
    }

    private com.example.csvbatch.blueprint.Blueprint.Input input(boolean header) {
        return new com.example.csvbatch.blueprint.Blueprint.Input("UTF-8", ",", "\"", "doubled-quote", false, null, header);
    }

    private com.example.csvbatch.AppProperties limits(int columns, int field, int record) {
        return new com.example.csvbatch.AppProperties(false, temp, 2, columns, field, record, 100,
                16, 10000, 30, 3, "business_record",
                java.util.Map.of("customerId", new com.example.csvbatch.AppProperties.Property("customer_id", 64)));
    }

    @Test
    void bulkReadUsesUnderlyingBulkReader() throws Exception {
        BulkOnlyReader source = new BulkOnlyReader("id,name\n1,ok\n");
        StrictCsvReader reader = new StrictCsvReader(source, ',', '"', 128);
        char[] buffer = new char[64];
        while (reader.read(buffer, 0, buffer.length) != -1) { }
        assertThat(source.bulkReads).isGreaterThan(0);
    }

    private static final class BulkOnlyReader extends Reader {
        private final StringReader delegate;
        private int bulkReads;

        private BulkOnlyReader(String value) {
            delegate = new StringReader(value);
        }

        @Override
        public int read(char[] cbuf, int off, int len) throws IOException {
            bulkReads++;
            return delegate.read(cbuf, off, len);
        }

        @Override
        public int read() {
            throw new AssertionError("single-character read");
        }

        @Override
        public void close() {
            delegate.close();
        }
    }
}
