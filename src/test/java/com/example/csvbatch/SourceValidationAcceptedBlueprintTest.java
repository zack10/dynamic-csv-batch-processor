package com.example.csvbatch;

import com.example.csvbatch.blueprint.BlueprintLoader;
import com.example.csvbatch.normalization.SourceValidationTasklet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatCode;

class SourceValidationAcceptedBlueprintTest {
    @TempDir
    Path temp;

    @Test
    void validatesAcceptedBlueprintWithLegacyDuplicateConstantProperties() throws Exception {
        Path blueprint = Files.writeString(temp.resolve("blueprint.yaml"), """
                version: 1
                name: duplicate
                input:
                  encoding: UTF-8
                  delimiter: ","
                  quote: '"'
                  escapeMode: doubled-quote
                  header: true
                  ignoreEmptyRecords: true
                mappings:
                  - name: customer
                    oldIdValues: {source: {column: old}}
                    newIdValue: {source: {column: new}}
                    metadataToUpdate: {source: {constant: customerId}}
                  - name: department
                    oldIdValues: {source: {column: old}}
                    newIdValue: {source: {column: new}}
                    metadataToUpdate: {source: {constant: customerId}}
                """);
        Path input = Files.writeString(temp.resolve("input.csv"), """
                old,new
                old-value,new-value
                """);
        var config = new AppProperties(false, temp, 2, 128, 8192, 65536, 100, 16,
                10000, 30, 3, "business_record", Map.of(
                "customerId", new AppProperties.Property("customer_id", 64)));

        assertThatCode(() -> new SourceValidationTasklet(new BlueprintLoader(config), config)
                .validate(input, blueprint)).doesNotThrowAnyException();
    }
}
