package com.example.csvbatch;

import com.example.csvbatch.blueprint.BlueprintLoader;
import com.example.csvbatch.blueprint.MappingPlan;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class StripSuffixTransformTest {
    @TempDir
    Path temp;

    @Test
    void stripsOneMatchingSuffixAndLeavesOtherValuesAlone() throws Exception {
        assertThat(apply("A1-OLD-OLD", "'strip-suffix:-OLD'" )).isEqualTo("A1-OLD");
        assertThat(apply("A100-NEW", "'strip-suffix:-OLD'" )).isEqualTo("A100-NEW");
        assertThat(apply("A100", "'strip-suffix:'" )).isEqualTo("A100");
        assertThat(apply("A1-old", "'strip-suffix:-OLD'" )).isEqualTo("A1-old");
    }

    @Test
    void appliesSuffixTransformsInListedOrder() throws Exception {
        assertThat(apply("a1-old", "uppercase,'strip-suffix:-OLD'" )).isEqualTo("A1");
        assertThat(apply("a1-old", "'strip-suffix:-OLD',uppercase" )).isEqualTo("A1-OLD");
    }

    @Test
    void appliesSuffixToEachSplitListElement() throws Exception {
        String yaml = """
            version: 1
            name: list-transform-test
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
                  source: {constant: "A1-OLD-OLD|KEEP"}
                  split: {delimiter: "|", mode: literal}
                  transforms: ['strip-suffix:-OLD']
                newIdValue:
                  source: {constant: new}
                metadataToUpdate:
                  source: {constant: customerId}
            """;
        AppProperties config = config();
        var blueprint = new BlueprintLoader(config).load(write(yaml));
        var command = new MappingPlan(blueprint, null, config).apply(new String[0], 1).getFirst();
        assertThat(command.oldIdValues()).containsExactly("A1-OLD", "KEEP");
    }

    private String apply(String value, String transforms) throws Exception {
        AppProperties config = config();
        var blueprint = new BlueprintLoader(config).load(write(blueprint(value, transforms)));
        return new MappingPlan(blueprint, null, config).apply(new String[0], 1).getFirst().newIdValue();
    }

    private Path write(String yaml) throws Exception {
        Path file = temp.resolve("blueprint.yaml");
        Files.writeString(file, yaml);
        return file;
    }

    private String blueprint(String value, String transforms) {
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
            """.formatted(value, transforms);
    }

    private AppProperties config() {
        return new AppProperties(false, temp, 2, 128, 8192, 65536, 100, 16, 10000, 30, 3,
            "business_record", Map.of("customerId", new AppProperties.Property("customer_id", 64)));
    }
}
