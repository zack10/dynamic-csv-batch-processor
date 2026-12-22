package com.example.csvbatch;

import com.example.csvbatch.blueprint.Blueprint;
import com.example.csvbatch.blueprint.BlueprintLoader;
import com.example.csvbatch.blueprint.MappingPlan;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BlueprintMappingErrorPreservationTest {
    @TempDir
    Path temp;

    @Test
    void keepsBlueprintWideErrorsUnprefixed() throws Exception {
        assertThatThrownBy(() -> loader().load(write(base("version: 2"))))
                .hasMessage("Only blueprint version 1 is supported");
    }

    @Test
    void keepsInvalidAndDuplicateMappingNamesUnprefixed() throws Exception {
        String invalid = base("invalidMapping");
        assertThatThrownBy(() -> loader().load(write(invalid)))
                .hasMessage("Invalid mapping name");

        String duplicate = base("secondName: customer");
        assertThatThrownBy(() -> loader().load(write(duplicate)))
                .hasMessage("Duplicate mapping name: customer");
    }

    @Test
    void keepsDuplicateResolvedPropertiesUnprefixed() throws Exception {
        String yaml = base("secondProperty: customerId");
        assertThatThrownBy(() -> loader().load(write(yaml)))
                .hasMessage("Mappings customer and department update the same constant property: customerId");
    }

    @Test
    void keepsAcceptedBlueprintRulesAndAcceptedReloadBehaviour() throws Exception {
        String yaml = base("");
        BlueprintLoader limited = new BlueprintLoader(config(1));

        assertThatThrownBy(() -> limited.load(write(yaml)))
                .hasMessage("Invalid mapping count");
        assertThat(limited.loadAcceptedBlueprint(write(yaml)).mappings()).hasSize(2);
    }

    @Test
    void keepsValidationOrderWhenSeveralMappingValuesAreInvalid() throws Exception {
        BlueprintLoader loader = loader();
        Blueprint valid = loader.loadAcceptedBlueprint(write(base("")));
        Blueprint.Mapping mapping = valid.mappings().get(0);
        Blueprint.Value invalidOld = new Blueprint.Value(mapping.oldIdValues().source(), mapping.oldIdValues().split(),
                List.of("not-a-transform"), mapping.oldIdValues().dropEmpty(), mapping.oldIdValues().distinct(),
                mapping.oldIdValues().valueMap(), mapping.oldIdValues().onUnmapped());
        Blueprint.Value invalidNew = new Blueprint.Value(mapping.newIdValue().source(), mapping.newIdValue().split(),
                List.of("not-a-transform"), mapping.newIdValue().dropEmpty(), mapping.newIdValue().distinct(),
                mapping.newIdValue().valueMap(), mapping.newIdValue().onUnmapped());
        Blueprint invalid = new Blueprint(valid.version(), valid.name(), valid.input(), List.of(
                new Blueprint.Mapping(mapping.name(), invalidOld, invalidNew, mapping.metadataToUpdate()),
                valid.mappings().get(1)));
        assertThatThrownBy(() -> new BlueprintLoader(config(100)).validate(invalid))
                .hasMessage("Mapping customer, oldIdValues: Unknown transformation");
    }

    @Test
    void keepsUnknownYamlPropertyErrorsOutsideMappingContext() throws Exception {
        assertThatThrownBy(() -> loader().load(write(base("bogus: true"))))
                .hasMessageContaining("bogus")
                .hasMessageNotContaining("Mapping ");
    }

    @Test
    void keepsCsvProcessingErrorsOutsideLoadTimeMappingContext() throws Exception {
        String yaml = base("runtime: true");
        Blueprint blueprint = loader().load(write(yaml));
        MappingPlan plan = new MappingPlan(blueprint, null, config(2));

        assertThatThrownBy(() -> plan.apply(new String[]{"old"}, 7))
                .hasMessage("Source record 7, mapping department: Missing column index 1");
    }

    private BlueprintLoader loader() {
        return new BlueprintLoader(config(100));
    }

    private AppProperties config(int maxMappings) {
        return new AppProperties(false, temp, 2, 128, 8192, 65536, 2, maxMappings, 10000, 30, 3,
                "business_record", Map.of("customerId", new AppProperties.Property("customer_id", 64),
                        "departmentId", new AppProperties.Property("department_id", 32)));
    }

    private Path write(String yaml) throws Exception {
        return Files.writeString(temp.resolve("blueprint-" + System.nanoTime() + ".yaml"), yaml);
    }

    private String base(String option) {
        String secondName = option.contains("secondName") ? "customer" : "department";
        String secondProperty = option.contains("secondProperty") ? "customerId" : "departmentId";
        String invalidOld = option.contains("invalidOld") ? "transforms: [not-a-transform]" : "";
        String invalidNew = option.contains("invalidOld") ? "source: {constant: new}, transforms: [not-a-transform]" : "source: {constant: new}";
        String runtime = option.contains("runtime") ? "source: {index: 1}" : "source: {constant: new}";
        String name = "preserved";
        String firstMappingName = option.contains("invalidMapping") ? "not valid" : "customer";
        boolean versionTwo = option.contains("version: 2");
        String bogus = option.contains("bogus") ? "\n                bogus: true" : "";
        return """
                version: %d
                name: %s
                input:
                  encoding: UTF-8
                  delimiter: ","
                  quote: '"'
                  escapeMode: doubled-quote
                  header: false
                  ignoreEmptyRecords: true
                mappings:
                  - name: %s
                    oldIdValues: {source: {constant: old}, %s}
                    newIdValue: {%s}
                    metadataToUpdate: {source: {constant: customerId}}
                  - name: %s
                    oldIdValues: {source: {constant: old}}
                    newIdValue: {%s}
                    metadataToUpdate: {source: {constant: %s}}
                %s
                """.formatted(versionTwo ? 2 : 1, name, firstMappingName, invalidOld, invalidNew, secondName, runtime, secondProperty, bogus);
    }
}
