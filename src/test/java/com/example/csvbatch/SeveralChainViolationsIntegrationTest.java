package com.example.csvbatch;

import com.example.csvbatch.batch.SubmissionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {"app.launch=false", "app.chunk-size=1", "app.work-directory=target/integration-work",
    "spring.datasource.url=jdbc:h2:mem:several-chain-violations;DB_CLOSE_DELAY=-1"})
class SeveralChainViolationsIntegrationTest {
    @Autowired
    SubmissionService submissions;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void seed() {
        jdbc.execute("DELETE FROM business_record");
        jdbc.update("INSERT INTO business_record(customer_id, department_id) VALUES ('101', 'A1'), ('102', 'A2'), ('KEEP', 'KEEP')");
    }

    @Test
    void reportsOneDeterministicPairWhenSeveralChainsArePresent() throws Exception {
        String id = "several-chains-" + UUID.randomUUID();
        Path input = Path.of("target", id + ".csv");
        Files.writeString(input, "old_codes,replacement\n101,900\n900,901\n200,300\n300,301\n");

        var execution = submissions.submit(id, input, Path.of("examples/split-list.yaml"), "apply", false);

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM business_record WHERE customer_id='101'", Long.class)).isEqualTo(1);
        Path report = Path.of("target/integration-work", id, "report.json");
        assertThat(report).exists();
        assertThat(Path.of("target/integration-work", id, "manifest.json")).doesNotExist();
        String error = JsonMapper.builder().build().readTree(Files.readString(report)).path("errors").get(0).asText();
        assertThat(error).isEqualTo("java.lang.IllegalArgumentException: Replacement chains/cycles are unsupported in version 1 "
            + "at source record 1, property customerId: 101 -> 900 (record 1) and 900 -> 901 (record 2)");
    }
}
