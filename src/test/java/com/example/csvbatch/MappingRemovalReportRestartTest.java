package com.example.csvbatch;

import com.example.csvbatch.batch.SubmissionService;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import com.example.csvbatch.persistence.repository.StagedCommandRepository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {"app.launch=false", "app.chunk-size=1",
        "app.work-directory=target/integration-work",
        "spring.datasource.url=jdbc:h2:mem:mapping-removals-restart;DB_CLOSE_DELAY=-1"})
class MappingRemovalReportRestartTest {
    @Autowired SubmissionService submissions;
    @Autowired JdbcTemplate jdbc;
    @Autowired StagedCommandRepository stagedCommands;

    @Test
    void restoresCommittedMappingRemovalCountsAfterFailedChunk() throws Exception {
        assertThat(submissions).isInstanceOf(SubmissionService.class);
        assertThat(stagedCommands).isInstanceOf(StagedCommandRepository.class);
        String submission = "mapping-removals-restart-" + UUID.randomUUID();
        Path directory = Files.createTempDirectory("mapping-removals-restart");
        Path input = directory.resolve("source.csv");
        Path blueprint = directory.resolve("blueprint.yaml");
        Files.writeString(input, "old1,old2,old3,department_old,customer_new,department_new\n"
                + "101,,101,A1,900,A9\n"
                + "102,103,104,A2,901,A8\n");
        Files.writeString(blueprint, """
                version: 1
                name: mapping-removals-restart
                input:
                  encoding: UTF-8
                  delimiter: ","
                  quote: '"'
                  escapeMode: doubled-quote
                  header: true
                  ignoreEmptyRecords: true
                mappings:
                  - name: customer
                    oldIdValues:
                      source: {columns: [old1, old2, old3]}
                      dropEmpty: true
                      distinct: true
                    newIdValue:
                      source: {column: customer_new}
                    metadataToUpdate:
                      source: {constant: customerId}
                  - name: department
                    oldIdValues:
                      source: {column: department_old}
                    newIdValue:
                      source: {column: department_new}
                    metadataToUpdate:
                      source: {constant: departmentId}
                """);

        jdbc.execute("ALTER TABLE staged_command ADD CONSTRAINT reject_second_mapping_report_source "
                + "CHECK (source_record <> 2 OR submission_id <> '" + submission + "')");
        try {
            var failed = submissions.submit(submission, input, blueprint, "validate-only", false);
            assertThat(failed.getStatus()).isEqualTo(BatchStatus.FAILED);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM staged_command WHERE submission_id=?",
                    Long.class, submission)).isEqualTo(2);
        } finally {
            jdbc.execute("ALTER TABLE staged_command DROP CONSTRAINT reject_second_mapping_report_source");
        }

        var resumed = submissions.submit(submission, input, blueprint, "validate-only", false);
        assertThat(resumed.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        var persisted = stagedCommands.mappingRemovals(submission);
        assertThat(persisted).hasSize(2);
        assertThat(persisted.get(0).dropEmptyRemoved()).isEqualTo(1);
        assertThat(persisted.get(0).distinctRemoved()).isEqualTo(1);
        assertThat(persisted.get(1).dropEmptyRemoved()).isZero();
        assertThat(persisted.get(1).distinctRemoved()).isZero();

        JsonNode report = JsonMapper.builder().build().readTree(Files.readString(
                Path.of("target/integration-work", submission, "report.json")));
        JsonNode removals = report.path("mappingRemovals");
        assertThat(removals).hasSize(2);

        JsonNode customer = removals.get(0);
        assertThat(customer.path("mappingIndex").intValue()).isZero();
        assertThat(customer.path("mappingName").stringValue()).isEqualTo("customer");
        assertWholeNumber(customer.path("dropEmptyRemoved"), 1);
        assertWholeNumber(customer.path("distinctRemoved"), 1);

        JsonNode department = removals.get(1);
        assertThat(department.path("mappingIndex").intValue()).isEqualTo(1);
        assertThat(department.path("mappingName").stringValue()).isEqualTo("department");
        assertWholeNumber(department.path("dropEmptyRemoved"), 0);
        assertWholeNumber(department.path("distinctRemoved"), 0);

        // Counts and totals include only the committed records, once each.
        assertThat(report.path("status").stringValue()).isEqualTo("COMPLETED");
        assertThat(report.path("mode").stringValue()).isEqualTo("validate-only");
        assertThat(report.path("sourceRecordsCommitted").longValue()).isEqualTo(2);
        assertThat(report.path("canonicalCommands").longValue()).isEqualTo(4);
        assertThat(report.path("expandedOldValues").longValue()).isEqualTo(6);
    }

    private static void assertWholeNumber(JsonNode node, long expected) {
        assertThat(node.isIntegralNumber()).isTrue();
        assertThat(node.longValue()).isEqualTo(expected);
    }
}
