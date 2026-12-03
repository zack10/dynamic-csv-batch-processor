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
        "spring.datasource.url=jdbc:h2:mem:wide-source-records-report;DB_CLOSE_DELAY=-1"})
class WideSourceRecordsReportTest {
    @Autowired
    SubmissionService submissions;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void seed() {
        jdbc.execute("DELETE FROM business_record");
        jdbc.update("INSERT INTO business_record(customer_id, department_id) VALUES ('101', 'A1'), ('102', 'A2')");
    }

    @Test
    void reportsSourceRecordsRatherThanCommands() throws Exception {
        String id = "wide-report-" + UUID.randomUUID();
        var execution = submissions.submit(id, Path.of("examples/wide.csv"), Path.of("examples/wide.yaml"), "validate-only", false);

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        var report = JsonMapper.builder().build().readTree(Files.readString(
                Path.of("target/integration-work", id, "report.json")));

        assertThat(report.path("sourceRecordsRead").asLong()).isEqualTo(2);
        assertThat(report.path("canonicalCommands").asLong()).isEqualTo(4);
    }
}
