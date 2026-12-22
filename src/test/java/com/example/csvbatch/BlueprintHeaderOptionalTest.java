package com.example.csvbatch;

import com.example.csvbatch.blueprint.BlueprintLoader;
import com.example.csvbatch.normalization.SourceCommandReader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.infrastructure.item.ExecutionContext;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BlueprintHeaderOptionalTest {
    @TempDir
    Path temp;

    private static AppProperties config(Path work) {
        return new AppProperties(false, work, 2, 128, 8192, 65536, 100, 16, 10000, 30, 3,
                "business_record", Map.of("customerId", new AppProperties.Property("customer_id", 64),
                        "departmentId", new AppProperties.Property("department_id", 32)));
    }

    @Test
    void omittedHeaderDefaultsToTrueAndConsumesFirstLineAsHeader() throws Exception {
        String yaml = Files.readString(Path.of("examples/split-list.yaml"))
                .replace("  header: true\n", "");
        Path blueprintPath = temp.resolve("omitted-header.yaml");
        Path csvPath = temp.resolve("input.csv");
        Files.writeString(blueprintPath, yaml);
        Files.writeString(csvPath, "old_codes,replacement\n101|102,900\n");

        var blueprint = new BlueprintLoader(config(temp)).load(blueprintPath);
        assertThat(blueprint.input().header()).isTrue();
        var reader = new SourceCommandReader(csvPath, blueprint, config(temp));
        reader.open(new ExecutionContext());
        try {
            var command = reader.read().getFirst();
            assertThat(command.oldIdValues()).containsExactly("101", "102");
            assertThat(command.newIdValue()).isEqualTo("900");
            assertThat(reader.read()).isNull();
        } finally {
            reader.close();
        }
    }

    @Test
    void explicitFalseTreatsFirstLineAsDataForPositionalBlueprint() throws Exception {
        Path blueprintPath = temp.resolve("positional.yaml");
        Path csvPath = temp.resolve("input.csv");
        Files.writeString(blueprintPath, Files.readString(Path.of("examples/positional.yaml")));
        Files.writeString(csvPath, "101,102,900\n");

        var blueprint = new BlueprintLoader(config(temp)).load(blueprintPath);
        assertThat(blueprint.input().header()).isFalse();
        var reader = new SourceCommandReader(csvPath, blueprint, config(temp));
        reader.open(new ExecutionContext());
        try {
            var command = reader.read().getFirst();
            assertThat(command.oldIdValues()).containsExactly("101", "102");
            assertThat(command.newIdValue()).isEqualTo("900");
        } finally {
            reader.close();
        }
    }

    @Test
    void namedSelectorsAreRejectedWhenHeaderIsFalse() throws Exception {
        Path blueprintPath = temp.resolve("named-without-header.yaml");
        Files.writeString(blueprintPath, Files.readString(Path.of("examples/split-list.yaml"))
                .replace("  header: true", "  header: false"));

        assertThatThrownBy(() -> new BlueprintLoader(config(temp)).load(blueprintPath))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Mapping replace-customer, oldIdValues: Named selectors require header: true");
    }

    @Test
    void nonBooleanHeaderIsRejected() throws Exception {
        Path blueprintPath = temp.resolve("invalid-header.yaml");
        Files.writeString(blueprintPath, Files.readString(Path.of("examples/split-list.yaml"))
                .replace("  header: true", "  header: \"yes\""));

        assertThatThrownBy(() -> new BlueprintLoader(config(temp)).load(blueprintPath))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("input.header and input.ignoreEmptyRecords must be explicit booleans");
    }

    @Test
    void ignoreEmptyRecordsRemainsRequired() throws Exception {
        Path blueprintPath = temp.resolve("missing-ignore-empty.yaml");
        Files.writeString(blueprintPath, Files.readString(Path.of("examples/split-list.yaml"))
                .replace("  ignoreEmptyRecords: true\n", ""));

        assertThatThrownBy(() -> new BlueprintLoader(config(temp)).load(blueprintPath))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("input.header and input.ignoreEmptyRecords must be explicit booleans");
    }
}
