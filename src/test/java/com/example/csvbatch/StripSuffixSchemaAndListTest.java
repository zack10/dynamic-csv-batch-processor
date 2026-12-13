package com.example.csvbatch;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class StripSuffixSchemaAndListTest {
    @Test
    void schemaAcceptsParameterizedAndEmptyStripSuffixForms() throws Exception {
        JsonNode schema = new JsonMapper().readTree(Files.readString(Path.of("schema/blueprint.schema.json")));
        String pattern = schema.at("/$defs/transforms/items/anyOf").get(1).get("pattern").asText();
        Pattern transformPattern = Pattern.compile(pattern);

        assertThat(transformPattern.matcher("strip-suffix:-OLD").matches()).isTrue();
        assertThat(transformPattern.matcher("strip-suffix:").matches()).isTrue();
        assertThat(transformPattern.matcher("strip-prefix:OLD-").matches()).isTrue();
        assertThat(transformPattern.matcher("not-a-transform").matches()).isFalse();
    }
}
