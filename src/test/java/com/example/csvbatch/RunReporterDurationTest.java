package com.example.csvbatch;

import com.example.csvbatch.batch.RunReporter;
import com.example.csvbatch.persistence.projection.ReplacementRunCounters;
import com.example.csvbatch.persistence.projection.StagedCommandSummary;
import com.example.csvbatch.persistence.repository.ReplacementPropertyCountRepository;
import com.example.csvbatch.persistence.repository.ReplacementRunRepository;
import com.example.csvbatch.persistence.repository.StagedCommandRepository;
import com.example.csvbatch.persistence.repository.StagedPairRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.repository.JobRepository;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RunReporterDurationTest {
    private final StagedCommandRepository commands = mock(StagedCommandRepository.class);
    private final StagedPairRepository pairs = mock(StagedPairRepository.class);
    private final ReplacementRunRepository runs = mock(ReplacementRunRepository.class);
    private final ReplacementPropertyCountRepository propertyCounts = mock(ReplacementPropertyCountRepository.class);
    private final JobRepository jobRepository = mock(JobRepository.class);

    @Test
    void writesWholeMillisecondDurationWithoutChangingExistingFields() throws Exception {
        JobExecution execution = execution(LocalDateTime.of(2025, 1, 1, 0, 0),
                LocalDateTime.of(2025, 1, 1, 0, 0, 1, 234_000_000));
        Path directory = write(execution);

        var report = JsonMapper.builder().build().readTree(Files.readString(directory.resolve("report.json")));
        assertThat(report.path("durationMillis").isNumber()).isTrue();
        assertThat(report.path("durationMillis").longValue()).isEqualTo(1234L);
        assertThat(report.path("submissionId").asText()).isEqualTo("duration-test");
        assertThat(report.path("startedAt").asText()).isEqualTo("2025-01-01T00:00");
        assertThat(report.path("finishedAt").asText()).isEqualTo("2025-01-01T00:00:01.234");
    }

    @ParameterizedTest
    @ValueSource(strings = {"started", "finished"})
    void writesNullWhenEitherTimestampIsMissing(String missingTimestamp) throws Exception {
        JobExecution execution = execution("started".equals(missingTimestamp) ? null : LocalDateTime.of(2025, 1, 1, 0, 0),
                "finished".equals(missingTimestamp) ? null : LocalDateTime.of(2025, 1, 1, 0, 0, 1));
        Path directory = write(execution);

        var report = JsonMapper.builder().build().readTree(Files.readString(directory.resolve("report.json")));
        assertThat(report.path("durationMillis").isNull()).isTrue();
    }

    private JobExecution execution(LocalDateTime startedAt, LocalDateTime finishedAt) {
        var parameters = new JobParametersBuilder().addString("submissionId", "duration-test")
                .addString("mode", "apply").toJobParameters();
        var execution = new JobExecution(1L, new JobInstance(1L, "replacementJob"), parameters);
        execution.setStartTime(startedAt);
        execution.setEndTime(finishedAt);
        when(commands.summarizeBySubmissionId("duration-test")).thenReturn(new StagedCommandSummary(2, 3));
        when(runs.findCountersBySubmissionId("duration-test"))
                .thenReturn(java.util.Optional.of(new ReplacementRunCounters(4, 5, 6, 7)));
        return execution;
    }

    private Path write(JobExecution execution) throws Exception {
        when(pairs.countById_SubmissionId("duration-test")).thenReturn(3L);
        when(pairs.countNoOpsBySubmissionId("duration-test")).thenReturn(0L);
        when(pairs.countRedundantBySubmissionId("duration-test")).thenReturn(0L);
        when(propertyCounts.findBySubmissionId("duration-test")).thenReturn(java.util.List.of());
        Path directory = Files.createTempDirectory("run-reporter-duration");
        new RunReporter(commands, pairs, runs, propertyCounts, jobRepository).write(execution, directory);
        return directory;
    }
}
