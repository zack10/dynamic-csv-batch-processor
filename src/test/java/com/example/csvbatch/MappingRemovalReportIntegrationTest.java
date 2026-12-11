package com.example.csvbatch;

import com.example.csvbatch.batch.RunReporter;
import com.example.csvbatch.batch.SubmissionService;
import com.example.csvbatch.normalization.StagingWriter;
import com.example.csvbatch.persistence.repository.StagedCommandExportRepository;
import com.example.csvbatch.persistence.repository.StagedCommandRepository;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {"app.launch=false", "app.chunk-size=1",
        "app.work-directory=target/integration-work",
        "spring.datasource.url=jdbc:h2:mem:mapping-removals;DB_CLOSE_DELAY=-1"})
class MappingRemovalReportIntegrationTest {
    @Autowired SubmissionService submissions;
    @Autowired RunReporter reporter;
    @Autowired StagedCommandRepository stagedCommands;
    @Autowired StagedCommandExportRepository exportedCommands;

    @Test
    void headerOnlyCsvReportsZeroRemovalsForEveryMapping() throws Exception {
        String id = "mapping-removals-header-only-" + UUID.randomUUID();
        Path input = Path.of("target", id + ".csv");
        Files.writeString(input, "old_customer,new_customer,old_department,new_department\n");

        var execution = submissions.submit(id, input, Path.of("examples/wide.yaml"), "validate-only", false);

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        reporter.write(execution, Path.of("target/integration-work", id));
        JsonNode report = JsonMapper.builder().build().readTree(Files.readString(
                Path.of("target/integration-work", id, "report.json")));
        JsonNode removals = report.path("mappingRemovals");
        assertThat(removals).hasSize(2);
        for (JsonNode removal : removals) {
            assertWholeNumber(removal.path("dropEmptyRemoved"), 0);
            assertWholeNumber(removal.path("distinctRemoved"), 0);
        }
    }

    @Test
    void headerOnlyCsvStillValidatesScalarMappingHeaders() throws Exception {
        String id = "mapping-removals-missing-header-" + UUID.randomUUID();
        Path input = Path.of("target", id + ".csv");
        Files.writeString(input, "old_customer,new_customer,old_department\n");

        var execution = submissions.submit(id, input, Path.of("examples/wide.yaml"), "validate-only", false);

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
    }

    @Test
    void reportsCommittedRemovalsForEachMappingAndPreservesReportTotals() throws Exception {
        Path directory = Files.createTempDirectory("mapping-removals");
        Path input = directory.resolve("source.csv");
        Path blueprint = directory.resolve("blueprint.yaml");
        Files.writeString(input, "old1,old2,old3,customer_new,department_old,department_new\n"
                + "101,,101,900,A1,A9\n"
                + "102,103,104,901,A2,A8\n");
        Files.writeString(blueprint, """
                version: 1
                name: mapping-removals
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

        String id = "mapping-removals-" + UUID.randomUUID();
        var execution = submissions.submit(id, input, blueprint, "validate-only", false);
        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(StagingWriter.class).isNotNull(); // normalization persists through this writer
        var persistedRemovals = stagedCommands.mappingRemovals(id);
        assertThat(persistedRemovals).hasSize(2);
        assertThat(persistedRemovals.get(0).dropEmptyRemoved()).isEqualTo(1);
        assertThat(persistedRemovals.get(0).distinctRemoved()).isEqualTo(1);
        assertThat(persistedRemovals.get(1).dropEmptyRemoved()).isZero();
        assertThat(persistedRemovals.get(1).distinctRemoved()).isZero();
        assertThat(exportedCommands.findExportBatch(id, 0)).hasSize(4);
        reporter.write(execution, Path.of("target/integration-work", id));

        JsonNode report = JsonMapper.builder().build()
                .readTree(Files.readString(Path.of("target/integration-work", id, "report.json")));
        JsonNode removals = report.path("mappingRemovals");
        assertThat(removals.isArray()).isTrue();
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

        // These pre-existing report fields must retain their normal values.
        assertThat(report.path("status").stringValue()).isEqualTo("COMPLETED");
        assertThat(report.path("mode").stringValue()).isEqualTo("validate-only");
        assertThat(report.path("sourceRecordsCommitted").longValue()).isEqualTo(2);
        assertThat(report.path("canonicalCommands").longValue()).isEqualTo(4);
        assertThat(report.path("expandedOldValues").longValue()).isEqualTo(6);

        // Rebuilding a completed report must use the persisted staged counters,
        // rather than recounting the already-normalized old-value lists.
        Path reportPath = Path.of("target/integration-work", id, "report.json");
        Files.delete(reportPath);
        assertThat(submissions.submit(id, input, blueprint, "validate-only", false).getStatus())
                .isEqualTo(BatchStatus.COMPLETED);
        JsonNode restored = JsonMapper.builder().build().readTree(Files.readString(reportPath));
        assertThat(restored.path("mappingRemovals").toString()).isEqualTo(removals.toString());
        assertThat(restored.path("sourceRecordsCommitted").longValue()).isEqualTo(2);
        assertThat(restored.path("canonicalCommands").longValue()).isEqualTo(4);
    }

    private static void assertWholeNumber(JsonNode node, long expected) {
        assertThat(node.isIntegralNumber()).isTrue();
        assertThat(node.longValue()).isEqualTo(expected);
    }
}
