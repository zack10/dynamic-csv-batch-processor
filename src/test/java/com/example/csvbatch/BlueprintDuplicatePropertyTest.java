package com.example.csvbatch;

import com.example.csvbatch.blueprint.BlueprintLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BlueprintDuplicatePropertyTest {
    @TempDir
    Path temp;

    private static AppProperties config(Path work) {
        return new AppProperties(false, work, 2, 128, 8192, 65536, 100, 16, 10000, 30, 3,
                "business_record", Map.of("customerId", new AppProperties.Property("customer_id", 64),
                "departmentId", new AppProperties.Property("department_id", 32)));
    }

    @Test
    void rejectsDuplicateConstantPropertiesWithBothMappingNames() throws Exception {
        Path path = write("""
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
                  - name: customer-again
                    oldIdValues: {source: {column: old}}
                    newIdValue: {source: {column: new}}
                    metadataToUpdate: {source: {constant: customerId}}
                """);

        assertThatThrownBy(() -> new BlueprintLoader(config(temp)).load(path))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("customer")
                .hasMessageContaining("customer-again")
                .hasMessageContaining("customerId");
    }

    @Test
    void reloadsAcceptedBlueprintWithLegacyDuplicateConstants() throws Exception {
        Path path = write("""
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
                  - name: customer-again
                    oldIdValues: {source: {column: old}}
                    newIdValue: {source: {column: new}}
                    metadataToUpdate: {source: {constant: customerId}}
                """);

        assertThat(new BlueprintLoader(config(temp)).loadAcceptedBlueprint(path).mappings()).hasSize(2);
    }

    @Test
    void allowsColumnSourcedPropertiesAndDistinctConstants() throws Exception {
        assertThat(new BlueprintLoader(config(temp)).load(Path.of("examples/wide.yaml")).mappings()).hasSize(2);

        Path path = write("""
                version: 1
                name: columns
                input:
                  encoding: UTF-8
                  delimiter: ","
                  quote: '"'
                  escapeMode: doubled-quote
                  header: true
                  ignoreEmptyRecords: true
                mappings:
                  - name: first
                    oldIdValues: {source: {column: old}}
                    newIdValue: {source: {column: new}}
                    metadataToUpdate:
                      source: {column: property_one}
                      valueMap: {CUSTOM: customerId}
                      onUnmapped: error
                  - name: second
                    oldIdValues: {source: {column: old}}
                    newIdValue: {source: {column: new}}
                    metadataToUpdate:
                      source: {column: property_two}
                      valueMap: {CUSTOM: customerId}
                      onUnmapped: error
                """);

        assertThat(new BlueprintLoader(config(temp)).load(path).mappings()).hasSize(2);
    }

    private Path write(String yaml) throws Exception {
        Path path = temp.resolve("blueprint.yaml");
        Files.writeString(path, yaml);
        return path;
    }
}
