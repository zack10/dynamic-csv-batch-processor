package com.example.csvbatch;

import com.example.csvbatch.execution.GlobalValidator;
import com.example.csvbatch.persistence.repository.StagedPairValidationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Duration;
import java.util.ArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {"app.launch=false", "spring.datasource.url=jdbc:h2:mem:chain-repository;DB_CLOSE_DELAY=-1"})
class SeveralChainViolationsRepositoryTest {
    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    StagedPairValidationRepository pairs;

    @Autowired
    GlobalValidator validator;

    @BeforeEach
    void clearStagedPairs() {
        jdbc.execute("DELETE FROM staged_pair");
    }

    @Test
    void selectsTheFirstConflictForRepositoryAndValidator() {
        jdbc.update("INSERT INTO replacement_run(submission_id, fingerprint, mode) VALUES ('conflicts', 'fingerprint', 'apply')");
        insert("conflicts", 1, "101", "902");
        insert("conflicts", 2, "200", "300");
        insert("conflicts", 3, "101", "900");

        var violation = pairs.findConflictingDestination("conflicts").orElseThrow();
        assertThat(violation.oldValue()).isEqualTo("101");
        assertThat(violation.newValue()).isEqualTo("902");
        assertThat(violation.sourceRecord()).isEqualTo(1);
        assertThat(violation.otherOldValue()).isEqualTo("101");
        assertThat(violation.otherNewValue()).isEqualTo("900");
        assertThat(violation.otherSourceRecord()).isEqualTo(3);

        assertThatThrownBy(() -> validator.validate("conflicts"))
            .isExactlyInstanceOf(IllegalArgumentException.class)
            .hasMessage("Conflicting destinations for the same old value at source record 1, property customerId: "
                + "101 -> 902 (record 1) and 101 -> 900 (record 3)");
    }

    @Test
    void identicalRowsDoNotCreateAnExpensiveConflictCheck() {
        jdbc.update("INSERT INTO replacement_run(submission_id, fingerprint, mode) VALUES ('identical', 'fingerprint', 'apply')");
        var args = new ArrayList<Object[]>(20_000);
        for (int i = 0; i < 20_000; i++) {
            args.add(new Object[]{"identical", i + 1L, "101", "900"});
        }
        jdbc.batchUpdate("INSERT INTO staged_pair(submission_id, source_record, mapping_index, pair_index, property_key, old_value, new_value) "
            + "VALUES (?, ?, 0, 0, 'customerId', ?, ?)", args);

        assertTimeoutPreemptively(Duration.ofSeconds(5), () ->
            assertThat(pairs.findConflictingDestination("identical")).isEmpty());
    }

    @Test
    void selectsTheFirstChainForRepositoryAndValidator() { 
        jdbc.update("INSERT INTO replacement_run(submission_id, fingerprint, mode) VALUES ('submission', 'fingerprint', 'apply')");
        insert("submission", 1, "101", "900");
        insert("submission", 2, "900", "901");
        insert("submission", 3, "200", "300");
        insert("submission", 4, "300", "301");

        var violation = pairs.findChainOrCycle("submission").orElseThrow();
        assertThat(violation.oldValue()).isEqualTo("101");
        assertThat(violation.newValue()).isEqualTo("900");
        assertThat(violation.sourceRecord()).isEqualTo(1);
        assertThat(violation.otherOldValue()).isEqualTo("900");
        assertThat(violation.otherNewValue()).isEqualTo("901");
        assertThat(violation.otherSourceRecord()).isEqualTo(2);

        assertThatThrownBy(() -> validator.validate("submission"))
            .isExactlyInstanceOf(IllegalArgumentException.class)
            .hasMessage("Replacement chains/cycles are unsupported in version 1 at source record 1, property customerId: "
                + "101 -> 900 (record 1) and 900 -> 901 (record 2)");
    }

    private void insert(String submission, long record, String oldValue, String newValue) {
        jdbc.update("INSERT INTO staged_pair(submission_id, source_record, mapping_index, pair_index, property_key, old_value, new_value) "
            + "VALUES (?, ?, 0, 0, 'customerId', ?, ?)", submission, record, oldValue, newValue);
    }
}
