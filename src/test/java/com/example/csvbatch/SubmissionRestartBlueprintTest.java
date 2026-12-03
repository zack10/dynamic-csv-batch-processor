package com.example.csvbatch;

import com.example.csvbatch.batch.SubmissionService;
import com.example.csvbatch.execution.Artifacts;
import com.example.csvbatch.normalization.CanonicalCodec;
import com.example.csvbatch.persistence.repository.SubmissionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.infrastructure.item.ExecutionContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {"app.launch=false", "app.chunk-size=1", "app.work-directory=target/integration-work",
        "spring.datasource.url=jdbc:h2:mem:integration;DB_CLOSE_DELAY=-1"})
class SubmissionRestartBlueprintTest {
    @Autowired SubmissionService submissions;
    @Autowired SubmissionRepository runs;
    @Autowired JobRepository jobs;
    @Autowired AppProperties config;
    @Autowired JdbcTemplate jdbc;
    @TempDir Path temp;

    @Test
    void restartsAcceptedDuplicateBlueprintFromFailedNormalization() throws Exception {
        String submission = "legacy-" + UUID.randomUUID();
        Path directory = Files.createDirectories(directory(submission));
        Path blueprint = Files.writeString(temp.resolve("blueprint.yaml"), Files.readString(Path.of("examples/wide.yaml"))
                .replace("constant: departmentId", "constant: customerId"));
        Path input = Files.writeString(temp.resolve("input.csv"), """
                old_customer,new_customer,old_department,new_department
                legacy-old,legacy-new,legacy-old,legacy-new
                """);
        var parameters = new JobParametersBuilder().addString("submissionId", submission, true)
                .addString("input", Files.copy(input, directory.resolve("source.csv")).toString(), false)
                .addString("blueprint", Files.copy(blueprint, directory.resolve("blueprint.yaml")).toString(), false)
                .addString("directory", directory.toString(), false)
                .addString("mode", "apply", false).toJobParameters();

        // Recreate a run accepted by the older engine that failed before normalization committed.
        runs.createRun(submission, fingerprint(input, blueprint, directory), "apply");
        var instance = jobs.createJobInstance("replacementJob", parameters);
        var failed = jobs.createJobExecution(instance, parameters, new ExecutionContext());
        var normalize = jobs.createStepExecution("normalize", failed);
        normalize.setStatus(BatchStatus.FAILED);
        normalize.setExitStatus(ExitStatus.FAILED);
        normalize.setEndTime(LocalDateTime.now());
        jobs.update(normalize);
        failed.setStatus(BatchStatus.FAILED);
        failed.setExitStatus(ExitStatus.FAILED);
        failed.setEndTime(LocalDateTime.now());
        jobs.update(failed);
        jdbc.update("INSERT INTO business_record(customer_id, department_id) VALUES ('legacy-old', 'legacy-department')");

        var restarted = submissions.submit(submission, input, blueprint, "apply", false);

        assertThat(restarted.getId()).isNotEqualTo(failed.getId());
        assertThat(restarted.getJobInstanceId()).isEqualTo(failed.getJobInstanceId());
        assertThat(restarted.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(jobs.getLastStepExecution(instance, "normalize").getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(jdbc.queryForObject("SELECT customer_id FROM business_record WHERE department_id='legacy-department'",
                String.class)).isEqualTo("legacy-new");
    }

    @Test
    void snapshotFailureDoesNotRegisterAnUnrestartableSubmission() throws Exception {
        String submission = "snapshot-" + UUID.randomUUID();
        Path directory = Files.createDirectories(directory(submission));
        Path blocked = Files.createDirectory(directory.resolve("source.csv"));
        Path input = Path.of("examples/wide.csv");
        Path blueprint = Path.of("examples/wide.yaml");

        assertThatThrownBy(() -> submissions.submit(submission, input, blueprint, "validate-only", false))
                .isInstanceOf(java.io.IOException.class);
        assertThat(runs.findFingerprint(submission)).isEmpty();
        Files.delete(blocked);

        assertThat(submissions.submit(submission, input, blueprint, "validate-only", false).getStatus())
                .isEqualTo(BatchStatus.COMPLETED);
    }

    private Path directory(String submission) {
        return config.workDirectory().toAbsolutePath().normalize().resolve(submission);
    }

    private String fingerprint(Path input, Path blueprint, Path directory) throws Exception {
        String description = CanonicalCodec.json(new TreeMap<>(Map.of("engine", "1", "input", Artifacts.sha256(input),
                "blueprint", Artifacts.sha256(blueprint), "mode", "apply", "table", config.targetTable(),
                "properties", new TreeMap<>(config.properties()), "directory", directory.toString())));
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(description.getBytes(StandardCharsets.UTF_8)));
    }
}
