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

class BoundedCsvRecordLimitTest {
    @TempDir
    Path temp;

    @Test
    void namesOversizedDataRecordAndConfiguredLimit() throws Exception {
        Path path = temp.resolve("orders.csv");
        Files.writeString(path, "old_codes,replacement\nshort,aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\n");
        var input = new Blueprint.Input("UTF-8", ",", "\"", "double", true, "", true);
        var limits = new AppProperties(false, temp, 2, 128, 8192, 30, 100, 16, 10000, 30, 3,
                "business_record", Map.of("customerId", new AppProperties.Property("customer_id", 64)));

        assertThatThrownBy(() -> {
            try (var csv = new BoundedCsv(path, input, limits)) {
                csv.next();
                csv.next();
            }
        }).hasRootCauseMessage("CSV record 1 in orders.csv exceeds maxRecordChars limit of 30");
    }

    @Test
    void ignoresEmptyRecordsWhenNumberingDataRecords() throws Exception {
        Path path = temp.resolve("orders.csv");
        Files.writeString(path, "old_codes,replacement\n\nsmall,ok\n\nlarge,aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\n");
        var input = new Blueprint.Input("UTF-8", ",", "\"", "double", true, "", true);
        var limits = limits(30);

        assertThatThrownBy(() -> {
            try (var csv = new BoundedCsv(path, input, limits)) {
                while (csv.next() != null) {
                    // consume the header and the first data record
                }
            }
        }).hasRootCauseMessage("CSV record 2 in orders.csv exceeds maxRecordChars limit of 30");
    }

    @Test
    void acceptsRecordAtTheConfiguredLimit() throws Exception {
        Path path = temp.resolve("orders.csv");
        Files.writeString(path, "value\n123456789\n");
        var input = new Blueprint.Input("UTF-8", ",", "\"", "double", true, "", true);
        var limits = limits(10);

        try (var csv = new BoundedCsv(path, input, limits)) {
            assertThat(csv.next()).containsExactly("value");
            assertThat(csv.next()).containsExactly("123456789");
            assertThat(csv.next()).isNull();
        }
    }

    private AppProperties limits(int maxRecordChars) {
        return new AppProperties(false, temp, 2, 128, 8192, maxRecordChars, 100, 16, 10000, 30, 3,
                "business_record", Map.of("customerId", new AppProperties.Property("customer_id", 64)));
    }
}
