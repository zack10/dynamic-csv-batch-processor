package com.example.csvbatch;

import com.example.csvbatch.batch.RunReporter;
import com.example.csvbatch.batch.SubmissionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {"app.launch=false", "app.chunk-size=1", "app.work-directory=target/integration-work",
        "spring.datasource.url=jdbc:h2:mem:run-reporter-source-records;DB_CLOSE_DELAY=-1"})
class RunReporterSourceRecordsIntegrationTest {
    @Autowired
    SubmissionService submissionService;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    RunReporter runReporter;

    @BeforeEach
    void seed() {
        jdbc.execute("DELETE FROM business_record");
        jdbc.update("INSERT INTO business_record(customer_id, department_id) VALUES ('101', 'A1'), ('102', 'A2')");
    }

    @Test
    void runReporterWritesZeroForHeaderOnlyCsv() throws Exception {
        String submission = "report-header-only-" + UUID.randomUUID();
        Path input = Path.of("target", submission + ".csv");
        Files.writeString(input, "old_customer,new_customer,old_department,new_department\n");

        var execution = submissionService.submit(submission, input, Path.of("examples/wide.yaml"), "validate-only", false);
        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);

        Path directory = Path.of("target/integration-work", submission);
        runReporter.write(execution, directory);
        JsonNode report = readReport(directory);
        assertThat(report.path("sourceRecordsRead").asLong()).isZero();
    }

    @Test
    void runReporterWritesCommittedTotalAfterRestart() throws Exception {
        String submission = "report-restart-" + UUID.randomUUID();
        jdbc.execute("ALTER TABLE staged_command ADD CONSTRAINT reject_second_source CHECK (source_record <> 2 OR submission_id <> '" + submission + "')");
        try {
            var failed = submissionService.submit(submission, Path.of("examples/wide.csv"), Path.of("examples/wide.yaml"), "validate-only", false);
            assertThat(failed.getStatus()).isEqualTo(BatchStatus.FAILED);
        } finally {
            jdbc.execute("ALTER TABLE staged_command DROP CONSTRAINT reject_second_source");
        }

        var resumed = submissionService.submit(submission, Path.of("examples/wide.csv"), Path.of("examples/wide.yaml"), "validate-only", false);
        assertThat(resumed.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        Path directory = Path.of("target/integration-work", submission);
        runReporter.write(resumed, directory);
        assertThat(readReport(directory).path("sourceRecordsRead").asLong()).isEqualTo(2);
    }

    private JsonNode readReport(Path directory) throws Exception {
        return JsonMapper.builder().build().readTree(Files.readString(directory.resolve("report.json")));
    }
}
