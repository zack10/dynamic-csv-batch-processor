package com.example.csvbatch;

import com.example.csvbatch.blueprint.BlueprintLoader;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {"app.launch=false", "app.max-mappings=1"})
class AcceptedBlueprintMappingLimitTest {
    @Autowired
    BlueprintLoader blueprints;

    @Test
    void acceptedBlueprintCanRestoreWhenCurrentMappingLimitIsLower() throws Exception {
        Path blueprint = Files.createTempFile("accepted-blueprint", ".yaml");
        Files.writeString(blueprint, """
                version: 1
                name: accepted-blueprint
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
                    newIdValue: {source: {column: replacement}}
                    metadataToUpdate: {source: {constant: customerId}}
                  - name: second
                    oldIdValues: {source: {column: old}}
                    newIdValue: {source: {column: replacement}}
                    metadataToUpdate: {source: {constant: departmentId}}
                """);

        assertThatThrownBy(() -> blueprints.load(blueprint))
                .hasMessageContaining("Invalid mapping count");
        assertThat(blueprints.loadAcceptedBlueprint(blueprint).mappings()).hasSize(2);
    }
}
