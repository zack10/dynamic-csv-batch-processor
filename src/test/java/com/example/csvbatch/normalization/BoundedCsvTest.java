package com.example.csvbatch.normalization;

import com.example.csvbatch.AppProperties;
import com.example.csvbatch.blueprint.Blueprint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BoundedCsvTest {
    @TempDir
    Path temp;

    @Test
    void namesOversizedRecordWhenReadingNext() throws Exception {
        Path csv = temp.resolve("input.csv");
        String prefix = "a\n".repeat(33_000);
        Files.writeString(csv, prefix + "12345678901");

        try (var reader = new BoundedCsv(csv, format(false), limits(10))) {
            assertThatThrownBy(() -> {
                for (int i = 0; i < 33_001; i++) {
                    reader.next();
                }
            }).hasRootCauseMessage("CSV record 33001 exceeds configured raw character limit of 10");
        }
    }

    @Test
    void keepsParserEmptyLineSetting() throws Exception {
        Path csv = temp.resolve("input.csv");
        Files.writeString(csv, "header\n\nvalue");

        try (var reader = new BoundedCsv(csv, format(true), limits(100))) {
            assertThat(reader.next()).containsExactly("header");
            assertThat(reader.next()).containsExactly("value");
            assertThat(reader.next()).isNull();
        }
    }

    private static Blueprint.Input format(boolean ignoreEmptyRecords) {
        return new Blueprint.Input("UTF-8", ",", "\"", "double", false,
                "name", ignoreEmptyRecords);
    }

    private static AppProperties limits(int maxRecordChars) {
        return new AppProperties(false, Path.of("target"), 2, 128, 100, maxRecordChars,
                100, 16, 10000, 30, 3, "business_record",
                Map.of("customerId", new AppProperties.Property("customer_id", 64)));
    }
}
