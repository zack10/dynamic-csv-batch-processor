package com.example.csvbatch.batch;

import com.example.csvbatch.blueprint.BlueprintLoader;
import com.example.csvbatch.execution.Artifacts;
import com.example.csvbatch.persistence.repository.ReplacementRunRepository;
import com.example.csvbatch.persistence.repository.ReplacementPropertyCountRepository;
import com.example.csvbatch.persistence.repository.StagedCommandRepository;
import com.example.csvbatch.persistence.repository.StagedPairRepository;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

@Component
public class RunReporter {
    private final StagedCommandRepository commands;
    private final StagedPairRepository pairs;
    private final ReplacementRunRepository runs;
    private final ReplacementPropertyCountRepository propertyCounts;
    private final JobRepository repository;
    private final BlueprintLoader blueprints;

    public RunReporter(StagedCommandRepository commands, StagedPairRepository pairs,
                       ReplacementRunRepository runs, ReplacementPropertyCountRepository propertyCounts,
                       JobRepository repository) {
        this(commands, pairs, runs, propertyCounts, repository, null);
    }

    @Autowired
    public RunReporter(StagedCommandRepository commands, StagedPairRepository pairs,
                       ReplacementRunRepository runs, ReplacementPropertyCountRepository propertyCounts,
                       JobRepository repository, BlueprintLoader blueprints) {
        this.commands = commands;
        this.pairs = pairs;
        this.runs = runs;
        this.propertyCounts = propertyCounts;
        this.repository = repository;
        this.blueprints = blueprints;
    }

    public void write(JobExecution execution, Path directory) throws Exception {
        String submission = execution.getJobParameters().getString("submissionId");
        var result = new LinkedHashMap<String, Object>();
        result.put("submissionId", submission);
        result.put("executionId", execution.getId());
        result.put("status", execution.getStatus().name());
        result.put("mode", execution.getJobParameters().getString("mode"));
        result.put("startedAt", String.valueOf(execution.getStartTime()));
        result.put("finishedAt", String.valueOf(execution.getEndTime()));
        result.put("durationMillis", execution.getStartTime() == null || execution.getEndTime() == null
                ? null : Duration.between(execution.getStartTime(), execution.getEndTime()).toMillis());
        var summary = commands.summarizeBySubmissionId(submission);
        result.put("sourceRecordsCommitted", summary.sourceRecordsCommitted());
        result.put("sourceRecordsRead", summary.sourceRecordsCommitted());
        result.put("canonicalCommands", summary.canonicalCommands());
        result.put("expandedOldValues", pairs.countById_SubmissionId(submission));
        result.put("noOpPairs", pairs.countNoOpsBySubmissionId(submission));
        result.put("redundantPairs", pairs.countRedundantBySubmissionId(submission));
        var removalTotals = commands.mappingRemovals(submission);
        if (blueprints == null) {
            result.put("mappingRemovals", removalTotals.stream().map(removal -> {
                var mapping = new LinkedHashMap<String, Object>();
                mapping.put("mappingIndex", removal.mappingIndex());
                mapping.put("mappingName", removal.mappingName());
                mapping.put("dropEmptyRemoved", removal.dropEmptyRemoved());
                mapping.put("distinctRemoved", removal.distinctRemoved());
                return mapping;
            }).toList());
        } else {
            var totals = new LinkedHashMap<Integer, com.example.csvbatch.persistence.projection.MappingRemovalSummary>();
            removalTotals.forEach(removal -> totals.put(removal.mappingIndex(), removal));
            var blueprint = blueprints.loadAcceptedBlueprint(directory.resolve("blueprint.yaml"));
            result.put("mappingRemovals", java.util.stream.IntStream.range(0, blueprint.mappings().size()).mapToObj(index -> {
                var removal = totals.get(index);
                var mapping = new LinkedHashMap<String, Object>();
                mapping.put("mappingIndex", index);
                mapping.put("mappingName", blueprint.mappings().get(index).name());
                mapping.put("dropEmptyRemoved", removal == null ? 0L : removal.dropEmptyRemoved());
                mapping.put("distinctRemoved", removal == null ? 0L : removal.distinctRemoved());
                return mapping;
            }).toList());
        }
        var counters = runs.findCountersBySubmissionId(submission)
                .orElseThrow(() -> new IllegalStateException("Missing replacement run: " + submission));
        var database = new LinkedHashMap<String, Object>();
        database.put("sql_statements", counters.sqlStatements());
        database.put("affected_rows", counters.affectedRows());
        database.put("zero_matches", counters.zeroMatches());
        database.put("unknown_counts", counters.unknownCounts());
        var updatedByProperty = new LinkedHashMap<String, Long>();
        propertyCounts.findBySubmissionId(submission)
                .forEach(count -> updatedByProperty.put(count.propertyKey(), count.updatedRows()));
        database.put("updated_rows_by_property", updatedByProperty);
        result.put("database", database);
        var steps = new LinkedHashMap<String, Object>();
        for (String name : new String[]{"preflight", "normalize", "validateCommands", "publishCanonical", "applyUpdates"}) {
            var step = repository.getLastStepExecution(execution.getJobInstance(), name);
            if (step != null) steps.put(name, Map.of("status", step.getStatus().name(), "read", step.getReadCount(),
                    "written", step.getWriteCount(), "rollbacks", step.getRollbackCount(),
                    "committedSourceRecord", step.getExecutionContext().getLong("source.records", 0L),
                    "committedCanonicalRecord", step.getExecutionContext().getLong("canonical.records", 0L)));
        }
        result.put("steps", steps);
        result.put("errors", execution.getAllFailureExceptions().stream().map(Throwable::toString).toList());
        result.put("notes", "Counts describe committed work. Zero matches may include duplicate mappings. Affected rows are update events, not distinct records.");
        Artifacts.writeJson(directory.resolve("report.json"), result);
    }
}
