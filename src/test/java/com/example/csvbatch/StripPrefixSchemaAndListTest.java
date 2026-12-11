package com.example.csvbatch;

import com.example.csvbatch.blueprint.BlueprintLoader;
import com.example.csvbatch.blueprint.MappingPlan;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class StripPrefixSchemaAndListTest {
    @TempDir
    Path temp;

    @Test
    void schemaAcceptsParameterizedAndEmptyStripPrefixForms() throws Exception {
        JsonNode schema = new JsonMapper().readTree(Files.readString(Path.of("schema/blueprint.schema.json")));
        JsonNode transformItems = schema.at("/$defs/transforms/items/anyOf");
        String pattern = transformItems.get(1).get("pattern").asText();
        Pattern prefixPattern = Pattern.compile(pattern);

        assertThat(prefixPattern.matcher("strip-prefix:OLD-").matches()).isTrue();
        assertThat(prefixPattern.matcher("strip-prefix:").matches()).isTrue();
        assertThat(prefixPattern.matcher("not-a-transform").matches()).isFalse();
        JsonNode enumValues = transformItems.get(0).get("enum");
        assertThat(enumValues.get(0).asText()).isEqualTo("trim");
        assertThat(enumValues.get(1).asText()).isEqualTo("uppercase");
        assertThat(enumValues.get(2).asText()).isEqualTo("lowercase");
        assertThat(enumValues.get(3).asText()).isEqualTo("strip-leading-zeros");
    }

    @Test
    void transformsListElementsBeforeDroppingEmptyAndRemovingDuplicates() throws Exception {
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
                  source: {constant: "OLD-|OLD-1|OLD-1|LEGACY-1"}
                  split: {delimiter: "|", mode: literal}
                  transforms: ['strip-prefix:OLD-']
                  dropEmpty: true
                  distinct: true
                newIdValue:
                  source: {constant: new}
                metadataToUpdate:
                  source: {constant: customerId}
            """;
        AppProperties config = config();
        Path file = temp.resolve("blueprint.yaml");
        Files.writeString(file, yaml);
        var blueprint = new BlueprintLoader(config).load(file);
        var command = new MappingPlan(blueprint, null, config).apply(new String[0], 1).getFirst();

        assertThat(command.oldIdValues()).containsExactly("1", "LEGACY-1");
        assertThat(command.dropEmptyRemoved()).isEqualTo(1);
        assertThat(command.distinctRemoved()).isEqualTo(1);
    }

    @Test
    void mappingPlanAppliesPrefixToEachSplitElementBeforeListFiltering() throws Exception {
        String yaml = """
            version: 1
            name: ordered-list-transform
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
                  source: {constant: "OLD-|OLD-2|OLD-2|KEEP"}
                  split: {delimiter: "|", mode: literal}
                  transforms: ["strip-prefix:OLD-"]
                  dropEmpty: true
                  distinct: true
                newIdValue:
                  source: {constant: new}
                metadataToUpdate:
                  source: {constant: customerId}
            """;
        Path file = temp.resolve("ordered-list.yaml");
        Files.writeString(file, yaml);
        AppProperties config = config();
        BlueprintLoader loader = new BlueprintLoader(config);
        MappingPlan plan = new MappingPlan(loader.load(file), null, config);

        var commands = plan.apply(new String[0], 1);
        assertThat(commands).hasSize(1);
        assertThat(commands.getFirst().oldIdValues()).containsExactly("2", "KEEP");
        assertThat(commands.getFirst().dropEmptyRemoved()).isEqualTo(1);
        assertThat(commands.getFirst().distinctRemoved()).isEqualTo(1);
    }

    private AppProperties config() {
        return new AppProperties(false, temp, 2, 128, 8192, 65536, 100, 16, 10000, 30, 3,
            "business_record", Map.of("customerId", new AppProperties.Property("customer_id", 64)));
    }
}
