package com.example.csvbatch;

import com.example.csvbatch.blueprint.BlueprintLoader;
import com.example.csvbatch.normalization.SourceCommandReader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.infrastructure.item.ExecutionContext;
import org.springframework.batch.infrastructure.item.ItemStreamException;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CsvSyntaxErrorTest {
    @TempDir
    Path temp;

    @Test
    void reportsUnexpectedQuoteAtLogicalSourceRecord() throws Exception {
        assertFailure("old_codes,replacement\n1,ok\n2,ab\"c\n", "Unexpected quote inside unquoted CSV field", "source record 2");
    }

    @Test
    void reportsUnterminatedQuoteAtLogicalSourceRecord() throws Exception {
        assertFailure("old_codes,replacement\n1,ok\n2,\"never closes\n", "Unterminated quoted CSV field", "source record 2");
    }

    @Test
    void reportsRawLimitAndLogicalSourceRecord() throws Exception {
        assertFailure("old_codes,replacement\n1,ok\n2,abcdefghijklmnopqrstuvwxyzabcdefghijklmnopqrstuvwxyz\n", "CSV record exceeds configured raw character limit", "source record 2", "30");
    }

    @Test
    void preservesWrongColumnCountNumbering() throws Exception {
        assertFailure("old_codes,replacement\n1\n", "Wrong column count at source record 1");
    }

    @Test
    void reportsOversizedFirstDataRecord() throws Exception {
        assertFailure("old_codes,replacement\n1,abcdefghijklmnopqrstuvwxyzabcdefghijklmnopqrstuvwxyz\n",
                "CSV record exceeds configured raw character limit", "source record 1", "30");
    }

    @Test
    void identifiesMalformedHeaderAsHeader() throws Exception {
        assertFailure("old_codes,replac\"ement\n1,ok\n", "Unexpected quote inside unquoted CSV field", "in the header");
    }

    @Test
    void retainedBlankRecordIsIncluded() throws Exception {
        assertFailure(retainedBlueprint(), "old_codes,replacement\n1,ok\n\n2,ab\"c\n",
                "Unexpected quote inside unquoted CSV field", "source record 3");
    }

    @Test
    void retainedBlankWithCrLfIsIncludedOnce() throws Exception {
        assertFailure(retainedBlueprint(), "old_codes,replacement\r\n1,ok\r\n\r\n2,ab\"c\r\n",
                "Unexpected quote inside unquoted CSV field", "source record 3");
    }

    @Test
    void ignoredBlankRecordDoesNotChangeSyntaxRecordNumber() throws Exception {
        assertFailure("old_codes,replacement\n1,ok\n\n2,ab\"c\n", "Unexpected quote inside unquoted CSV field", "source record 2");
    }

    @Test
    void multilineFieldCountsAsOneLogicalRecord() throws Exception {
        assertFailure("old_codes,replacement\n\"1,\nfoo\",ok\n\n2,ab\"c\n",
                "Unexpected quote inside unquoted CSV field", "source record 2");
    }

    @Test
    void strictReaderValidatesMultilineRecordsBeforeLaterSyntaxError() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> {
            Class<?> type = Class.forName("com.example.csvbatch.normalization.StrictCsvReader");
            var constructor = type.getDeclaredConstructor(java.io.Reader.class, char.class, char.class, int.class);
            constructor.setAccessible(true);
            var strict = (java.io.Reader) constructor.newInstance(new java.io.StringReader("\"a,\nb\",ok\n\n2,ab\"c\n"), ',', '\"', 128);
            char[] buffer = new char[64];
            while (strict.read(buffer, 0, buffer.length) != -1) { }
        }).hasMessageContaining("Unexpected quote inside unquoted CSV field");
    }

    @Test
    void numbersSyntaxRecordsWithoutAHeader() throws Exception {
        assertFailure(Path.of("examples/positional.yaml"), "a,b,c\nq,ab\"c\n", "Unexpected quote inside unquoted CSV field", "source record 2");
    }

    @Test
    void preservesExceptionTypeForOpenSyntaxFailure() throws Exception {
        Path csv = temp.resolve("types.csv");
        Files.writeString(csv, "old_codes,replacement\n1,ok\n2,ab\"c\n");
        var blueprint = new BlueprintLoader(config()).load(Path.of("examples/split-list.yaml"));

        var openingReader = new SourceCommandReader(csv, blueprint, config());
        assertThatThrownBy(() -> openingReader.open(new ExecutionContext()))
                .isInstanceOf(ItemStreamException.class)
                .hasMessageContaining("source record 2");
    }

    @Test
    void preservesReadTimeExceptionTypeAndMessageAfterSuccessfulOpen() throws Exception {
        Path csv = temp.resolve("read-time.csv");
        String validRecord = "1," + "x".repeat(20) + "\n";
        Files.writeString(csv, "old_codes,replacement\n" + validRecord.repeat(3000) + "2,ab\"c\n");
        var blueprint = new BlueprintLoader(config()).load(Path.of("examples/split-list.yaml"));
        var reader = new SourceCommandReader(csv, blueprint, config());
        reader.open(new ExecutionContext());
        try {
            assertThatThrownBy(() -> {
                for (int i = 0; i < 3000; i++) {
                    reader.read();
                }
            })
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Unexpected quote inside unquoted CSV field at source record 3001");
        } finally {
            reader.close();
        }
    }

    @Test
    void preservesCheckpointFloorWhenOpenSkipsRecords() throws Exception {
        Path csv = temp.resolve("restart.csv");
        Files.writeString(csv, "old_codes,replacement\n1,ok\n2,ab\"c\n");
        var blueprint = new BlueprintLoader(config()).load(Path.of("examples/split-list.yaml"));
        var context = new ExecutionContext();
        context.putLong("source.records", 1L);

        assertThatThrownBy(() -> new SourceCommandReader(csv, blueprint, config()).open(context))
                .isInstanceOf(ItemStreamException.class)
                .hasMessageContaining("source record 2");
    }

    @Test
    void doesNotAddRecordNumberToMissingHeaderFailure() throws Exception {
        Path csv = temp.resolve("missing-header.csv");
        Files.writeString(csv, "old_codes,other\n1,ok\n");
        var blueprint = new BlueprintLoader(config()).load(Path.of("examples/split-list.yaml"));

        assertThatThrownBy(() -> new SourceCommandReader(csv, blueprint, config()).open(new ExecutionContext()))
                .isInstanceOf(ItemStreamException.class)
                .hasMessage("Missing header: replacement")
                .hasCauseInstanceOf(IllegalArgumentException.class)
                .cause()
                .hasMessage("Missing header: replacement");
    }

    @Test
    void doesNotAddRecordNumberToShortenedCheckpointFailure() throws Exception {
        Path csv = temp.resolve("shortened.csv");
        Files.writeString(csv, "old_codes,replacement\n1,ok\n");
        var blueprint = new BlueprintLoader(config()).load(Path.of("examples/split-list.yaml"));
        var context = new ExecutionContext();
        context.putLong("source.records", 2L);

        assertThatThrownBy(() -> new SourceCommandReader(csv, blueprint, config()).open(context))
                .isInstanceOf(ItemStreamException.class)
                .hasMessage("Cannot open source CSV")
                .hasCauseInstanceOf(IllegalArgumentException.class)
                .cause()
                .hasMessage("Input shortened since checkpoint");
    }

    @Test
    void reportsDuplicateHeaderNameInOpenFailure() throws Exception {
        Path csv = temp.resolve("duplicate-header.csv");
        Files.writeString(csv, "old_codes,replacement,replacement\n1,ok,ok\n");
        var limits = configWithLimits(128, 8192, 200);
        var blueprint = new BlueprintLoader(limits).load(Path.of("examples/split-list.yaml"));

        assertThatThrownBy(() -> new SourceCommandReader(csv, blueprint, limits).open(new ExecutionContext()))
                .isInstanceOf(ItemStreamException.class)
                .hasMessage("Duplicate header: replacement")
                .hasCauseInstanceOf(IllegalArgumentException.class)
                .cause()
                .hasMessage("Duplicate header: replacement");
    }

    @Test
    void reportsEmptyHeaderNameWithItsColumnInOpenFailure() throws Exception {
        Path csv = temp.resolve("empty-header.csv");
        Files.writeString(csv, "old_codes,,replacement\n1,,ok\n");
        var blueprint = new BlueprintLoader(config()).load(Path.of("examples/split-list.yaml"));

        assertThatThrownBy(() -> new SourceCommandReader(csv, blueprint, config()).open(new ExecutionContext()))
                .isInstanceOf(ItemStreamException.class)
                .hasMessage("Empty header at column 2")
                .hasCauseInstanceOf(IllegalArgumentException.class)
                .cause()
                .hasMessage("Empty header at column 2");
    }

    @Test
    void reportsMissingCsvHeaderForEmptySource() throws Exception {
        Path csv = temp.resolve("empty-source.csv");
        Files.writeString(csv, "");
        var blueprint = new BlueprintLoader(config()).load(Path.of("examples/split-list.yaml"));

        assertThatThrownBy(() -> new SourceCommandReader(csv, blueprint, config()).open(new ExecutionContext()))
                .isInstanceOf(ItemStreamException.class)
                .hasMessage("Missing CSV header")
                .hasCauseInstanceOf(IllegalArgumentException.class)
                .cause()
                .hasMessage("Missing CSV header");
    }

    @Test
    void reportsMissingCsvHeaderForBlankOnlySource() throws Exception {
        Path csv = temp.resolve("blank-source.csv");
        Files.writeString(csv, "\n\n");
        var blueprint = new BlueprintLoader(config()).load(Path.of("examples/split-list.yaml"));

        assertThatThrownBy(() -> new SourceCommandReader(csv, blueprint, config()).open(new ExecutionContext()))
                .isInstanceOf(ItemStreamException.class)
                .hasMessage("Missing CSV header");
    }

    @Test
    void preservesSplitListRecordsAndCommandsThroughNormalReaderPath() throws Exception {
        var blueprint = new BlueprintLoader(config()).load(Path.of("examples/split-list.yaml"));
        try (com.example.csvbatch.normalization.BoundedCsv csv =
                     new com.example.csvbatch.normalization.BoundedCsv(Path.of("examples/split-list.csv"),
                             blueprint.input(), config())) {
            org.assertj.core.api.Assertions.assertThat(csv.next()).containsExactly("old_codes", "replacement");
            org.assertj.core.api.Assertions.assertThat(csv.next()).containsExactly("101|102", "900");
            org.assertj.core.api.Assertions.assertThat(csv.next()).isNull();
        }
        var reader = new SourceCommandReader(Path.of("examples/split-list.csv"), blueprint, config());
        reader.open(new ExecutionContext());
        try {
            org.assertj.core.api.Assertions.assertThat(reader.read())
                    .extracting(com.example.csvbatch.normalization.Command::oldIdValues,
                            com.example.csvbatch.normalization.Command::newIdValue,
                            com.example.csvbatch.normalization.Command::metadataToUpdate)
                    .containsExactly(org.assertj.core.api.Assertions.tuple(java.util.List.of("101", "102"), "900", "customerId"));
            org.assertj.core.api.Assertions.assertThat(reader.read()).isNull();
        } finally {
            reader.close();
        }
    }

    @Test
    void preservesWideRecordsAndCommandsThroughNormalReaderPath() throws Exception {
        var wideConfig = configForWideFixture();
        var blueprint = new BlueprintLoader(wideConfig).load(Path.of("examples/wide.yaml"));
        try (com.example.csvbatch.normalization.BoundedCsv csv =
                     new com.example.csvbatch.normalization.BoundedCsv(Path.of("examples/wide.csv"),
                             blueprint.input(), wideConfig)) {
            org.assertj.core.api.Assertions.assertThat(csv.next())
                    .containsExactly("old_customer", "new_customer", "old_department", "new_department");
            org.assertj.core.api.Assertions.assertThat(csv.next()).containsExactly("101", "900", "A1", "B1");
            org.assertj.core.api.Assertions.assertThat(csv.next()).containsExactly("102", "900", "A2", "B1");
            org.assertj.core.api.Assertions.assertThat(csv.next()).isNull();
        }
        var reader = new SourceCommandReader(Path.of("examples/wide.csv"), blueprint, wideConfig);
        reader.open(new ExecutionContext());
        try {
            var first = reader.read();
            org.assertj.core.api.Assertions.assertThat(first).extracting(
                            com.example.csvbatch.normalization.Command::metadataToUpdate)
                    .containsExactly("customerId", "departmentId");
            org.assertj.core.api.Assertions.assertThat(first).extracting(
                            com.example.csvbatch.normalization.Command::oldIdValues)
                    .containsExactly(java.util.List.of("101"), java.util.List.of("A1"));
            var second = reader.read();
            org.assertj.core.api.Assertions.assertThat(second).extracting(
                            com.example.csvbatch.normalization.Command::metadataToUpdate)
                    .containsExactly("customerId", "departmentId");
            org.assertj.core.api.Assertions.assertThat(second).extracting(
                            com.example.csvbatch.normalization.Command::oldIdValues)
                    .containsExactly(java.util.List.of("102"), java.util.List.of("A2"));
            org.assertj.core.api.Assertions.assertThat(reader.read()).isNull();
        } finally {
            reader.close();
        }
    }

    @Test
    void reportsRawRecordLimitAtSourceRecord() throws Exception {
        assertFailure("old_codes,replacement\n1,1234567890123456789012345678901\n", "CSV record exceeds configured", "source record 1");
    }

    @Test
    void reportsColumnLimitThroughSourceCommandReaderWithoutHeaderRecordNumber() throws Exception {
        String content = "old_codes,replacement\n1,900,extra\n";
        assertFailure(configWithLimits(2, 8192, 30), content, "Record has 3 columns; maximum is 2 at source record 1");
    }

    @Test
    void reportsFieldLimitThroughSourceCommandReaderWithoutHeaderRecordNumber() throws Exception {
        String content = "old_codes,replacement\n1,123456789012\n";
        assertFailure(configWithLimits(128, 11, 30), content, "Field is too large (maximum is 11 characters) at source record 1");
    }

    @Test
    void fastCsvRemovesCarriageReturnFromRowsAfterLfHeader() throws Exception {
        Path csv = temp.resolve("mixed-line-endings-one.csv");
        Files.writeString(csv, "old_codes,replacement\n1,900\r\n");
        var blueprint = new BlueprintLoader(config()).load(Path.of("examples/split-list.yaml"));
        try (var bounded = new com.example.csvbatch.normalization.BoundedCsv(csv, blueprint.input(), config())) {
            org.assertj.core.api.Assertions.assertThat(bounded.next()).containsExactly("old_codes", "replacement");
            org.assertj.core.api.Assertions.assertThat(bounded.next()).containsExactly("1", "900");
        }
    }

    @Test
    void fastCsvReadsRowsAfterCrLfHeaderWhenRowsUseLf() throws Exception {
        Path csv = temp.resolve("mixed-line-endings-two.csv");
        Files.writeString(csv, "old_codes,replacement\r\n1,900\n2,901\n");
        var blueprint = new BlueprintLoader(config()).load(Path.of("examples/split-list.yaml"));
        try (var bounded = new com.example.csvbatch.normalization.BoundedCsv(csv, blueprint.input(), config())) {
            org.assertj.core.api.Assertions.assertThat(bounded.next()).containsExactly("old_codes", "replacement");
            org.assertj.core.api.Assertions.assertThat(bounded.next()).containsExactly("1", "900");
            org.assertj.core.api.Assertions.assertThat(bounded.next()).containsExactly("2", "901");
        }
    }

    private void assertFailure(AppProperties limits, String content, String... expected) throws Exception {
        Path csv = temp.resolve("input-with-limits.csv");
        Files.writeString(csv, content);
        var blueprint = new BlueprintLoader(limits).load(Path.of("examples/split-list.yaml"));
        var reader = new SourceCommandReader(csv, blueprint, limits);
        assertThatThrownBy(() -> {
            reader.open(new ExecutionContext());
            reader.read();
            reader.read();
        }).satisfies(ex -> {
            for (String expectation : expected) {
                org.assertj.core.api.Assertions.assertThat(ex).hasMessageContaining(expectation);
            }
        });
    }

    private void assertFailure(String content, String... expected) throws Exception {
        assertFailure(Path.of("examples/split-list.yaml"), content, expected);
    }

    private void assertFailure(Path blueprintPath, String content, String... expected) throws Exception {
        Path csv = temp.resolve("input.csv");
        Files.writeString(csv, content);
        var blueprint = new BlueprintLoader(config()).load(blueprintPath);
        var reader = new SourceCommandReader(csv, blueprint, config());
        assertThatThrownBy(() -> {
            reader.open(new ExecutionContext());
            reader.read();
            reader.read();
        }).satisfies(ex -> {
            for (String expectation : expected) {
                org.assertj.core.api.Assertions.assertThat(ex).hasMessageContaining(expectation);
            }
        });
    }

    private Path retainedBlueprint() throws Exception {
        Path blueprint = temp.resolve("retained.yaml");
        Files.writeString(blueprint, """
                version: 1
                name: retained
                input:
                  encoding: UTF-8
                  delimiter: ","
                  quote: '"'
                  escapeMode: doubled-quote
                  header: true
                  ignoreEmptyRecords: false
                mappings:
                  - name: replace-customer
                    oldIdValues:
                      source: {column: old_codes}
                      split: {delimiter: "|", mode: literal}
                      transforms: [trim]
                      dropEmpty: true
                      distinct: true
                    newIdValue:
                      source: {column: replacement}
                    metadataToUpdate:
                      source: {constant: customerId}
                """);
        return blueprint;
    }

    private AppProperties configWithLimits(int columns, int fieldChars, int recordChars) {
        return new AppProperties(false, temp, 2, columns, fieldChars, recordChars, 100, 16, 10000, 30, 3,
                "business_record", java.util.Map.of("customerId", new AppProperties.Property("customer_id", 64)));
    }

    private AppProperties configForWideFixture() {
        return new AppProperties(false, temp, 2, 10, 8192, 100, 100, 16, 10000, 30, 3,
                "business_record", java.util.Map.of(
                        "customerId", new AppProperties.Property("customer_id", 64),
                        "departmentId", new AppProperties.Property("department_id", 64)));
    }

    private AppProperties config() {
        return new AppProperties(false, temp, 2, 128, 8192, 30, 100, 16, 10000, 30, 3,
                "business_record", java.util.Map.of("customerId", new AppProperties.Property("customer_id", 64)));
    }
}
