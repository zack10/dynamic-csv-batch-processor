package com.example.csvbatch;

import com.example.csvbatch.blueprint.Blueprint;
import com.example.csvbatch.blueprint.BlueprintLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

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
        assertMessage("metadataToUpdate", "Unknown property: foo",
                "source: {constant: X}, valueMap: {Y: foo}, onUnmapped: error");
        assertMessage("metadataToUpdate", "Unmapped property value: X",
                "source: {constant: X}, valueMap: {Y: customerId}, onUnmapped: error");
        assertMessage("metadataToUpdate", "Property constant is empty after trimming",
                "source: {constant: ' '}, transforms: [trim]");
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

    @Test
    void validBlueprintsRemainAccepted() {
        assertDoesNotThrow(() -> new BlueprintLoader(diagnosticConfig()).load(
                write(blueprint("oldIdValues", "source: {columns: [id, code]}", true))));
    }

    @Test
    void explainsColumnListErrors() {
        assertReason("oldIdValues", "Invalid columns: columns list is empty", "source: {columns: []}");
        assertReason("oldIdValues", "Invalid columns: 3 columns exceeds the limit of 2", "source: {columns: [a, b, c]}");
        assertReason("oldIdValues", "Invalid columns: column 2 is blank", "source: {columns: [id, \"\"]}");
    }

    @Test
    void explainsIndexListErrors() {
        assertReason("oldIdValues", "Invalid indexes: indexes list is empty", "source: {indexes: []}");
        assertReason("oldIdValues", "Invalid indexes: 3 indexes exceeds the limit of 2", "source: {indexes: [0, 1, 0]}");
        assertReason("oldIdValues", "Invalid indexes: index 2 is outside the allowed range 0..1", "source: {indexes: [0, null]}");
        assertReason("oldIdValues", "Invalid indexes: index 2 is outside the allowed range 0..1", "source: {indexes: [0, -1]}");
        assertReason("oldIdValues", "Invalid indexes: index 2 is outside the allowed range 0..1", "source: {indexes: [0, 2]}");
    }

    @Test
    void explainsScalarIndexErrors() {
        assertReason("oldIdValues", "Invalid zero-based index: index 2 is outside the allowed range 0..1", "source: {index: 2}");
    }

    @Test
    void explainsSplitAndValueMapErrors() {
        assertReason("oldIdValues", "split requires a nonempty literal delimiter: mode must be literal",
                "source: {constant: old}, split: {mode: regex, delimiter: ','}");
        assertReason("oldIdValues", "split requires a nonempty literal delimiter: delimiter must be nonempty",
                "source: {constant: old}, split: {mode: literal}");
        assertReason("metadataToUpdate", "valueMap requires onUnmapped: error: valueMap must not be empty",
                "source: {constant: departmentId}, valueMap: {}, onUnmapped: error");
        assertReason("metadataToUpdate", "valueMap requires onUnmapped: error: onUnmapped must be error",
                "source: {constant: departmentId}, valueMap: {x: departmentId}, onUnmapped: skip");
    }

    @Test
    void explainsLineBreakDelimiterAndQuoteErrors() {
        assertInputMessage("Invalid delimiter/quote: delimiter must not be a line break", "\n", "'");
        assertInputMessage("Invalid delimiter/quote: quote must not be a line break", ",", "\n");
    }

    @Test
    void explainsMissingColumnEntry() {
        assertReason("oldIdValues", "Invalid columns: column 2 is blank", "source: {columns: [id, null]}");
    }

    @Test
    void reportsFirstReasonWhenListHasMultipleProblems() {
        assertReason("oldIdValues", "Invalid columns: 3 columns exceeds the limit of 2",
                "source: {columns: [id, \"\", code]}");
        assertReason("oldIdValues", "Invalid indexes: 3 indexes exceeds the limit of 2",
                "source: {indexes: [0, null, 2]}");
    }

    @Test
    void explainsExplicitlyEmptySplitDelimiter() {
        assertReason("oldIdValues", "split requires a nonempty literal delimiter: delimiter must be nonempty",
                "source: {constant: old}, split: {mode: literal, delimiter: ''}");
    }

    @Test
    void explainsMissingValueMapOnUnmapped() {
        assertReason("metadataToUpdate", "valueMap requires onUnmapped: error: onUnmapped must be error",
                "source: {constant: departmentId}, valueMap: {x: departmentId}");
    }

    @Test
    void preservesMappingContextForBlankOldIdColumn() {
        assertThatThrownBy(() -> new BlueprintLoader(diagnosticConfig()).load(write(
                blueprint("oldIdValues", "source: {constant: old}", true).replaceFirst(
                        "oldIdValues: \\{source: \\{constant: old\\}\\}",
                        "oldIdValues: {source: {columns: [id, \"\"]}}"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Mapping customer, oldIdValues: Invalid columns: column 2 is blank");
    }

    private void assertReason(String part, String message, String value) {
        assertThatThrownBy(() -> new BlueprintLoader(diagnosticConfig()).load(write(blueprint(part, value, true))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Mapping " + (part.equals("metadataToUpdate") ? "department" : "department")
                        + ", " + part + ": " + message);
    }

    private void assertInputMessage(String message, String delimiter, String quote) {
        Blueprint.Input input = new Blueprint.Input("UTF-8", delimiter, quote, "doubled-quote", true, null, true);
        Blueprint.Value value = new Blueprint.Value(
                new Blueprint.Source(null, null, "old", null, null, null), null, null, null, null, null, null);
        Blueprint.Mapping mapping = new Blueprint.Mapping("customer", value, value, value);
        assertThatThrownBy(() -> new BlueprintLoader(diagnosticConfig()).validate(
                new Blueprint(1, "input-test", input, List.of(mapping))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(message);
    }

    private String inputBlueprint(String delimiter, String quote) {
        return """
            version: 1
            name: input-test
            input:
              encoding: UTF-8
              delimiter: %s
              quote: %s
              escapeMode: doubled-quote
              header: true
              ignoreEmptyRecords: true
            mappings:
              - name: customer
                oldIdValues: {source: {constant: old}}
                newIdValue: {source: {constant: new}}
                metadataToUpdate: {source: {constant: customerId}}
            """.formatted(delimiter, quote);
    }

    private AppProperties diagnosticConfig() {
        return new AppProperties(false, temp, 2, 2, 8192, 65536, 100, 16, 10000, 30, 3,
                "business_record", Map.of("customerId", new AppProperties.Property("customer_id", 64),
                        "departmentId", new AppProperties.Property("department_id", 32)));
    }

    private AppProperties config() {
        return new AppProperties(false, temp, 2, 128, 8192, 65536, 100, 16, 10000, 30, 3,
                "business_record", Map.of("customerId", new AppProperties.Property("customer_id", 64),
                        "departmentId", new AppProperties.Property("department_id", 32)));
    }
}
