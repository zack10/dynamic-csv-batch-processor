package com.example.csvbatch;

import com.example.csvbatch.execution.GlobalValidator;
import com.example.csvbatch.persistence.repository.StagedPairValidationRepository;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GlobalValidatorTest {
    @Test
    void reportsTheConcretePairSelectedAmongSeveralViolations() {
        var repository = mock(StagedPairValidationRepository.class);
        when(repository.findConflictingDestination("submission")).thenReturn(Optional.of(
            new StagedPairValidationRepository.Violation(1, "customerId", "101", "902", 3, "101", "900")));

        assertThatThrownBy(() -> new GlobalValidator(repository).validate("submission"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("Conflicting destinations for the same old value at source record 1, property customerId: "
                + "101 -> 902 (record 1) and 101 -> 900 (record 3)");
    }
}
