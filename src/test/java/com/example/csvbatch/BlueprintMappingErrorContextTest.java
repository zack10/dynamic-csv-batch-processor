package com.example.csvbatch;

import com.example.csvbatch.blueprint.BlueprintLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BlueprintMappingErrorContextTest {
    @TempDir
    Path temp;

    @Test
    void identifiesMappingAndPartForUnknownTransformations() {
        assertMessage("oldIdValues", "Unknown transformation",
                "source: {constant: old}, transforms: [not-a-transform]");
        assertMessage("newIdValue", "Unknown transformation",
                "source: {constant: new}, transforms: [not-a-transform]");
        assertMessage("metadataToUpdate", "Unknown transformation",
                "source: {constant: departmentId}, transforms: [not-a-transform]");
    }

    @Test
    void identifiesMappingForMetadataPropertyErrors() {
        assertMessage("metadataToUpdate", "Unknown property: foo",
                "source: {constant: foo}");
        assertMessage("metadataToUpdate", "Unmapped property value: X",
                "source: {constant: X}, valueMap: {Y: customerId}, onUnmapped: error");
        assertMessage("metadataToUpdate", "Property constant is empty after trimming",
                "source: {constant: ' '}, transforms: [trim]");
    }

    @Test
    void leavesUnknownYamlPropertiesUnprefixed() {
        String yaml = blueprint("newIdValue", "source: {constant: new}, bogus: true", true);
        assertThatThrownBy(() -> new BlueprintLoader(config()).load(write(yaml)))
                .hasMessageContaining("bogus");
    }

    @Test
    void identifiesMappingForInvalidNamedSelector() {
        assertMessage("oldIdValues", "Named selectors require header: true",
                "source: {column: old}", false);
    }

    private void assertMessage(String part, String message, String value) {
        assertMessage(part, message, value, true);
    }

    private void assertMessage(String part, String message, String value, boolean header) {
        String yaml = blueprint(part, value, header);
        assertThatThrownBy(() -> new BlueprintLoader(config()).load(write(yaml)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Mapping department, " + part + ": " + message);
    }

    private Path write(String yaml) {
        try {
            return Files.writeString(temp.resolve("blueprint.yaml"), yaml);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private String blueprint(String part, String value, boolean header) {
        String old = "oldIdValues: {source: {constant: old}}";
        String next = "newIdValue: {source: {constant: new}}";
        String property = "metadataToUpdate: {source: {constant: departmentId}}";
        if (part.equals("oldIdValues")) old = "oldIdValues: {" + value + "}";
        if (part.equals("newIdValue")) next = "newIdValue: {" + value + "}";
        if (part.equals("metadataToUpdate")) {
            property = "metadataToUpdate: {" + value + "}";
        }
        return """
            version: 1
            name: context-test
            input:
              encoding: UTF-8
              delimiter: ","
              quote: '"'
              escapeMode: doubled-quote
              header: %s
              ignoreEmptyRecords: true
            mappings:
              - name: customer
                oldIdValues: {source: {constant: old}}
                newIdValue: {source: {constant: new}}
                metadataToUpdate: {source: {constant: customerId}}
              - name: department
                %s
                %s
                %s
            """.formatted(header, old, next, property);
    }

    private AppProperties config() {
        return new AppProperties(false, temp, 2, 128, 8192, 65536, 100, 16, 10000, 30, 3,
                "business_record", Map.of("customerId", new AppProperties.Property("customer_id", 64),
                        "departmentId", new AppProperties.Property("department_id", 32)));
    }
}
