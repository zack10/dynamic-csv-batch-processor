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

class StripLeadingZerosTransformTest {
    @TempDir
    Path temp;

    @Test
    void stripsZerosOnlyFromDigitValues() throws Exception {
        assertThat(apply("007", "strip-leading-zeros")).isEqualTo("7");
        assertThat(apply("000", "strip-leading-zeros")).isEqualTo("0");
        assertThat(apply("0", "strip-leading-zeros")).isEqualTo("0");
        assertThat(apply("120", "strip-leading-zeros")).isEqualTo("120");
        assertThat(apply("A007", "strip-leading-zeros")).isEqualTo("A007");
    }

    @Test
    void preservesOrderAndComposesWithCaseTransforms() throws Exception {
        assertThat(apply(" 007 ", "trim, strip-leading-zeros")).isEqualTo("7");
        assertThat(apply(" 007 ", "strip-leading-zeros, trim")).isEqualTo("007");
        assertThat(apply("a007", "uppercase, strip-leading-zeros")).isEqualTo("A007");
        assertThat(apply("A007", "lowercase, strip-leading-zeros")).isEqualTo("a007");
    }

    @Test
    void emptyValueRemainsEmpty() throws Exception {
        String yaml = blueprint("", "strip-leading-zeros", true);
        MappingPlan mappingPlan = plan(yaml);
        // MappingPlan.apply validates IDs, so exercise the empty transform through the property value map.
        // A successful lookup of "" proves the transform left the empty value unchanged.
        assertThat(mappingPlan.apply(new String[0], 1).getFirst().metadataToUpdate()).isEqualTo("customerId");
    }

    @Test
    void unknownTransformIsRejectedWhenBlueprintLoads() {
        assertThatThrownBy(() -> plan(blueprint("007", "executeSql", false)))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("Mapping replace, newIdValue: Unknown transformation");
    }

    private String apply(String value, String transformList) throws Exception {
        var transforms = transformList.replace(", ", ",");
        MappingPlan mappingPlan = plan(blueprint(value, transforms, false));
        var result = mappingPlan.apply(new String[0], 1);
        return result.getFirst().newIdValue();
    }

    private MappingPlan plan(String yaml) {
        try {
            Path file = temp.resolve("blueprint.yaml");
            Files.writeString(file, yaml);
            var blueprint = new BlueprintLoader(config()).load(file);
            return new MappingPlan(blueprint, null, config());
        } catch (Exception e) {
            if (e instanceof RuntimeException runtime) throw runtime;
            throw new IllegalStateException(e);
        }
    }

    private String blueprint(String value, String transforms, boolean metadataEmpty) {
        String metadata = metadataEmpty
            ? "source: {constant: \"\"}\n      transforms: [" + transforms + "]\n      valueMap: {\"\": customerId}\n      onUnmapped: error"
            : "source: {constant: customerId}";
        String newValue = metadataEmpty ? "7" : value;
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
                  %s
            """.formatted(newValue, transforms, metadata);
    }

    private AppProperties config() {
        return new AppProperties(false, temp, 2, 128, 8192, 65536, 100, 16, 10000, 30, 3,
            "business_record", Map.of("customerId", new AppProperties.Property("customer_id", 64)));
    }
}
