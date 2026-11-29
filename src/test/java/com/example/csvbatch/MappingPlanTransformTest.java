package com.example.csvbatch.blueprint;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MappingPlanTransformTest {
    @Test
    void stripLeadingZerosLeavesEmptyValuesEmpty() {
        assertThat(MappingPlan.stripLeadingZeros("")).isEmpty();
    }
}
