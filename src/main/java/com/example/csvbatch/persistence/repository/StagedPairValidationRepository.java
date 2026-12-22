package com.example.csvbatch.persistence.repository;

import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Submission-wide relationship checks, excluding deliberate no-op replacements. */
@Repository
public class StagedPairValidationRepository {
    public record Violation(long sourceRecord, String propertyKey, String oldValue, String newValue,
                            long otherSourceRecord, String otherOldValue, String otherNewValue) {
    }

    private final JdbcTemplate jdbc;

    public StagedPairValidationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Violation> findConflictingDestination(String submissionId) {
        return findViolation("""
                SELECT p.source_record, p.property_key, p.old_value, p.new_value,
                       q.source_record, q.old_value, q.new_value
                FROM staged_pair p JOIN staged_pair q
                  ON q.submission_id = p.submission_id AND q.property_key = p.property_key
                 AND q.old_value = p.old_value AND q.new_value <> p.new_value
                WHERE p.submission_id = ? AND p.old_value <> p.new_value
                  AND q.old_value <> q.new_value
                  AND (p.source_record < q.source_record
                       OR (p.source_record = q.source_record AND p.mapping_index < q.mapping_index)
                       OR (p.source_record = q.source_record AND p.mapping_index = q.mapping_index
                           AND p.pair_index < q.pair_index))
                ORDER BY p.source_record, p.mapping_index, p.pair_index,
                         q.source_record, q.mapping_index, q.pair_index
                FETCH FIRST 1 ROW ONLY
                """, submissionId);
    }

    public Optional<Violation> findChainOrCycle(String submissionId) {
        return findViolation("""
                SELECT p.source_record, p.property_key, p.old_value, p.new_value,
                       q.source_record, q.old_value, q.new_value
                FROM staged_pair p JOIN staged_pair q
                  ON q.submission_id = p.submission_id AND q.property_key = p.property_key
                 AND q.old_value = p.new_value
                WHERE p.submission_id = ? AND p.old_value <> p.new_value
                  AND q.old_value <> q.new_value
                ORDER BY p.source_record, p.mapping_index, p.pair_index,
                         q.source_record, q.mapping_index, q.pair_index
                FETCH FIRST 1 ROW ONLY
                """, submissionId);
    }

    private Optional<Violation> findViolation(String sql, String submissionId) {
        return jdbc.query(sql, (rs, n) -> new Violation(rs.getLong(1), rs.getString(2),
                        rs.getString(3), rs.getString(4), rs.getLong(5), rs.getString(6), rs.getString(7)), submissionId)
                .stream().findFirst();
    }
}
