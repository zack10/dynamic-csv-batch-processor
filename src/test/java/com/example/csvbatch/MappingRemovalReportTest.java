package com.example.csvbatch;

import com.example.csvbatch.blueprint.Blueprint;
import com.example.csvbatch.blueprint.MappingPlan;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class MappingRemovalReportTest {
    @Test
    void commandRecordsValuesRemovedByMappingNormalization() {
        var source = new Blueprint.Source(null, null, null, List.of("a", "b", "c"), null, false);
        var old = new Blueprint.Value(source, null, List.of(), true, true, null, null);
        var value = new Blueprint.Value(new Blueprint.Source(null, null, "new", null, null, false), null,
                List.of(), false, false, null, null);
        var property = new Blueprint.Value(new Blueprint.Source(null, null, "customerId", null, null, false), null,
                List.of(), false, false, null, null);
        var blueprint = new Blueprint(1, "test", null, List.of(new Blueprint.Mapping("ids", old, value, property)));
        var limits = new AppProperties(false, Path.of("target"), 2, 128, 8192, 65536, 100, 16, 10000, 30, 3,
                "business_record", Map.of("customerId", new AppProperties.Property("customer_id", 64)));

        var command = new MappingPlan(blueprint, new String[]{"a", "b", "c"}, limits)
                .apply(new String[]{"101", "", "101"}, 1).getFirst();

        assertThat(command.oldIdValues()).containsExactly("101");
        assertThat(command.dropEmptyRemoved()).isEqualTo(1);
        assertThat(command.distinctRemoved()).isEqualTo(1);
    }
}
