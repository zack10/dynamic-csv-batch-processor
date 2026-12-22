package com.example.csvbatch;

import com.example.csvbatch.blueprint.BlueprintLoader;
import com.example.csvbatch.blueprint.MappingPlan;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StripPrefixTransformTest {
    @TempDir
    Path temp;

    @Test
    void stripsOnlyAConfiguredLeadingPrefix() throws Exception {
        assertThat(apply("OLD-12345", "'strip-prefix:OLD-'")).isEqualTo("12345");
        assertThat(apply("LEGACY-12345", "'strip-prefix:OLD-'")).isEqualTo("LEGACY-12345");
        assertThat(apply("anything", "'strip-prefix:'")).isEqualTo("anything");
        var emptyResult = plan(emptyPrefixBlueprint()).apply(new String[0], 1).getFirst();
        assertThat(emptyResult.metadataToUpdate()).isEqualTo("customerId");
    }

    @Test
    void preservesListedOrder() throws Exception {
        assertThat(apply("  OLD-abc  ", "trim,strip-prefix:OLD-,uppercase")).isEqualTo("ABC");
        assertThat(apply("  OLD-abc  ", "strip-prefix:OLD-,trim")).isEqualTo("OLD-abc");
    }

    @Test
    void appliesToListElementsAndPropertyValueMaps() throws Exception {
        String yaml = """
            version: 1
            name: transform-test
            input:
              encoding: UTF-8
              delimiter: ","
              quote: '"'
              escapeMode: doubled-quote
              header: false
              ignoreEmptyRecords: true
            mappings:
              - name: replace
                oldIdValues:
                  source: {constant: "OLD-1|OLD-2"}
                  split: {delimiter: "|", mode: literal}
                  transforms: ['strip-prefix:OLD-']
                newIdValue:
                  source: {constant: new}
                metadataToUpdate:
                  source: {constant: "OLD-kind"}
                  transforms: ['strip-prefix:OLD-']
                  valueMap: {kind: customerId}
                  onUnmapped: error
            """;
        var plan = plan(yaml);
        var command = plan.apply(new String[0], 1).getFirst();
        assertThat(command.oldIdValues()).containsExactly("1", "2");
        assertThat(command.metadataToUpdate()).isEqualTo("customerId");
    }

    @Test
    void unknownTransformIsStillRejected() {
        assertThatThrownBy(() -> plan(blueprint("value", "not-a-transform")))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("Mapping replace, newIdValue: Unknown transformation");
    }

    @Test
    void mappingPlanAppliesStripPrefixBeforeDropEmptyAndDistinct() {
        String yaml = """
            version: 1
            name: transform-test
            input:
              encoding: UTF-8
              delimiter: ","
              quote: '"'
              escapeMode: doubled-quote
              header: false
              ignoreEmptyRecords: true
            mappings:
              - name: replace
                oldIdValues:
                  source: {constant: "OLD-|OLD-1|OLD-1|KEEP"}
                  split: {delimiter: "|", mode: literal}
                  transforms: ["strip-prefix:OLD-"]
                  dropEmpty: true
                  distinct: true
                newIdValue:
                  source: {constant: new}
                metadataToUpdate:
                  source: {constant: customerId}
            """;
        var command = plan(yaml).apply(new String[0], 1).getFirst();
        assertThat(command.oldIdValues()).containsExactly("1", "KEEP");
        assertThat(command.dropEmptyRemoved()).isEqualTo(1);
        assertThat(command.distinctRemoved()).isEqualTo(1);
    }

    private String apply(String value, String transform) throws Exception {
        var plan = plan(blueprint(value, transform));
        return plan.apply(new String[0], 1).getFirst().newIdValue();
    }

    private MappingPlan plan(String yaml) {
        try {
            Path file = temp.resolve("blueprint.yaml");
            Files.writeString(file, yaml);
            var config = config();
            return new MappingPlan(new BlueprintLoader(config).load(file), null, config);
        } catch (Exception e) {
            if (e instanceof RuntimeException runtime) throw runtime;
            throw new IllegalStateException(e);
        }
    }

    private String blueprint(String value, String transform) {
        return """
            version: 1
            name: transform-test
            input:
              encoding: UTF-8
              delimiter: ","
              quote: '"'
              escapeMode: doubled-quote
              header: false
              ignoreEmptyRecords: true
            mappings:
              - name: replace
                oldIdValues:
                  source: {constant: old}
                newIdValue:
                  source: {constant: "%s"}
                  transforms: [%s]
                metadataToUpdate:
                  source: {constant: customerId}
            """.formatted(value, transform);
    }

    private String emptyPrefixBlueprint() {
        return """
            version: 1
            name: transform-test
            input:
              encoding: UTF-8
              delimiter: ","
              quote: '"'
              escapeMode: doubled-quote
              header: false
              ignoreEmptyRecords: true
            mappings:
              - name: replace
                oldIdValues:
                  source: {constant: old}
                newIdValue:
                  source: {constant: new}
                metadataToUpdate:
                  source: {constant: "OLD-"}
                  transforms: ['strip-prefix:OLD-']
                  valueMap: {"": customerId}
                  onUnmapped: error
            """;
    }

    private AppProperties config() {
        return new AppProperties(false, temp, 2, 128, 8192, 65536, 100, 16, 10000, 30, 3,
            "business_record", Map.of("customerId", new AppProperties.Property("customer_id", 64)));
    }
}
