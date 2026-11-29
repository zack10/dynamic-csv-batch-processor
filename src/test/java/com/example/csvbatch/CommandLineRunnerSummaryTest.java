package com.example.csvbatch;

import com.example.csvbatch.batch.CommandLineRunner;
import com.example.csvbatch.batch.SubmissionService;
import com.example.csvbatch.persistence.projection.StagedCommandSummary;
import com.example.csvbatch.persistence.repository.StagedCommandRepository;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.boot.DefaultApplicationArguments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CommandLineRunnerSummaryTest {
    @Test
    void summaryIncludesSourceRecordsRead() throws Exception {
        Logger logger = (Logger) LoggerFactory.getLogger(CommandLineRunner.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.setLevel(ch.qos.logback.classic.Level.ALL);
        logger.addAppender(appender);
        SubmissionService submissions = mock(SubmissionService.class);
        StagedCommandRepository commands = mock(StagedCommandRepository.class);
        JobExecution execution = mock(JobExecution.class);
        when(execution.getStatus()).thenReturn(BatchStatus.COMPLETED);
        when(execution.getId()).thenReturn(17L);
        when(submissions.submit("submission", java.nio.file.Path.of("input.csv"),
                java.nio.file.Path.of("blueprint.yaml"), "validate-only", false)).thenReturn(execution);
        when(commands.summarizeBySubmissionId("submission")).thenReturn(new StagedCommandSummary(2, 4));

        new CommandLineRunner(submissions, commands).run(new DefaultApplicationArguments(
                "--submissionId=submission", "--input=input.csv", "--blueprint=blueprint.yaml"));

        assertThat(appender.list).extracting(ILoggingEvent::getFormattedMessage)
                .anyMatch(message -> message.contains("sourceRecordsRead=2"));
        logger.detachAppender(appender);
    }
}
