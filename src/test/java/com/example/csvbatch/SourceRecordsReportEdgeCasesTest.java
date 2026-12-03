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
        "spring.datasource.url=jdbc:h2:mem:source-records-report-edge-cases;DB_CLOSE_DELAY=-1"})
class SourceRecordsReportEdgeCasesTest {
    @Autowired
    SubmissionService submissions;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    RunReporter reporter;

    @BeforeEach
    void seed() {
        jdbc.execute("DELETE FROM business_record");
        jdbc.update("INSERT INTO business_record(customer_id, department_id) VALUES ('101', 'A1'), ('102', 'A2')");
    }

    @Test
    void headerOnlyCsvReportsZeroSourceRecords() throws Exception {
        String id = "header-only-report-" + UUID.randomUUID();
        Path input = Path.of("target", id + ".csv");
        Files.writeString(input, "old_customer,new_customer,old_department,new_department\n");

        var execution = submissions.submit(id, input, Path.of("examples/wide.yaml"), "validate-only", false);

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        reporter.write(execution, Path.of("target/integration-work", id));
        var report = report(id);
        assertThat(report.path("sourceRecordsCommitted").asLong()).isEqualTo(0);
        assertThat(report.path("sourceRecordsRead").asLong()).isEqualTo(0);
        assertThat(report.path("canonicalCommands").asLong()).isEqualTo(0);
    }

    @Test
    void restartedRunReportsTotalSourceRecords() throws Exception {
        String id = "restarted-source-records-report-" + UUID.randomUUID();
        jdbc.execute("ALTER TABLE staged_command ADD CONSTRAINT reject_second_source CHECK (source_record <> 2 OR submission_id <> '" + id + "')");
        try {
            var failed = submissions.submit(id, Path.of("examples/wide.csv"), Path.of("examples/wide.yaml"), "validate-only", false);
            assertThat(failed.getStatus()).isEqualTo(BatchStatus.FAILED);
            assertThat(jdbc.queryForObject("SELECT MAX(source_record) FROM staged_command WHERE submission_id=?", Long.class, id))
                    .isEqualTo(1);
        } finally {
            jdbc.execute("ALTER TABLE staged_command DROP CONSTRAINT reject_second_source");
        }

        var resumed = submissions.submit(id, Path.of("examples/wide.csv"), Path.of("examples/wide.yaml"), "validate-only", false);

        assertThat(resumed.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        reporter.write(resumed, Path.of("target/integration-work", id));
        assertThat(report(id).path("sourceRecordsCommitted").asLong()).isEqualTo(2);
        assertThat(report(id).path("sourceRecordsRead").asLong()).isEqualTo(2);
    }

    private JsonNode report(String id) throws Exception {
        return JsonMapper.builder().build().readTree(Files.readString(
                Path.of("target/integration-work", id, "report.json")));
    }
}
