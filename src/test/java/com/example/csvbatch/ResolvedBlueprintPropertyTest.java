package com.example.csvbatch;

import com.example.csvbatch.blueprint.BlueprintLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ResolvedBlueprintPropertyTest {
    @TempDir
    Path temp;

    @Test
    void rejectsDifferentConstantsThatResolveToTheSameProperty() throws Exception {
        Path path = blueprint("source: {constant: ' customerId '}, transforms: [trim]",
                "source: {constant: customer}, transforms: [uppercase], valueMap: {CUSTOMER: customerId}, onUnmapped: error");

        assertThatThrownBy(() -> loader().load(path))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("first-selector")
                .hasMessageContaining("second-selector")
                .hasMessageContaining("customerId");
    }

    @Test
    void allowsIdenticalConstantsThatResolveToDifferentProperties() throws Exception {
        Path path = blueprint("source: {constant: alias}, valueMap: {alias: customerId}, onUnmapped: error",
                "source: {constant: alias}, valueMap: {alias: departmentId}, onUnmapped: error");

        assertThat(loader().load(path).mappings()).hasSize(2);
    }

    @Test
    void rejectsConstantMissingFromItsValueMap() throws Exception {
        Path path = blueprint("source: {constant: missing}, transforms: [uppercase], valueMap: {OTHER: customerId}, onUnmapped: error",
                "source: {constant: departmentId}");

        assertThatThrownBy(() -> loader().load(path))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unmapped property value: MISSING");
    }

    private BlueprintLoader loader() {
        return new BlueprintLoader(new AppProperties(false, temp, 2, 128, 8192, 65536, 100, 16, 10000, 30, 3,
                "business_record", Map.of("customerId", new AppProperties.Property("customer_id", 64),
                "departmentId", new AppProperties.Property("department_id", 32))));
    }

    private Path blueprint(String first, String second) throws Exception {
        return Files.writeString(temp.resolve("blueprint.yaml"), """
                version: 1
                name: resolved-properties
                input:
                  encoding: UTF-8
                  delimiter: ","
                  quote: '"'
                  escapeMode: doubled-quote
                  header: true
                  ignoreEmptyRecords: true
                mappings:
                  - name: first-selector
                    oldIdValues: {source: {column: old}}
                    newIdValue: {source: {column: new}}
                    metadataToUpdate: {%s}
                  - name: second-selector
                    oldIdValues: {source: {column: old}}
                    newIdValue: {source: {column: new}}
                    metadataToUpdate: {%s}
                """.formatted(first, second));
    }
}
