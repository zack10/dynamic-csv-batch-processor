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

    private record ConflictKey(String propertyKey, String oldValue) {
    }

    private record Pair(long sourceRecord, String propertyKey, String oldValue, String newValue) {
    }

    private final JdbcTemplate jdbc;

    public StagedPairValidationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Violation> findConflictingDestination(String submissionId) {
        var conflict = jdbc.query("""
                SELECT property_key, old_value
                FROM staged_pair
                WHERE submission_id = ? AND old_value <> new_value
                GROUP BY property_key, old_value
                HAVING COUNT(DISTINCT new_value) > 1
                ORDER BY MIN(source_record), MIN(mapping_index), MIN(pair_index)
                FETCH FIRST 1 ROW ONLY
                """, (rs, n) -> new ConflictKey(rs.getString(1), rs.getString(2)), submissionId)
                .stream().findFirst();
        if (conflict.isEmpty()) {
            return Optional.empty();
        }

        var key = conflict.get();
        var pairs = jdbc.query("""
                SELECT p.source_record, p.property_key, p.old_value, p.new_value
                FROM staged_pair p
                WHERE p.submission_id = ? AND p.property_key = ? AND p.old_value = ?
                  AND p.old_value <> p.new_value
                  AND NOT EXISTS (
                      SELECT 1 FROM staged_pair earlier
                      WHERE earlier.submission_id = p.submission_id
                        AND earlier.property_key = p.property_key
                        AND earlier.old_value = p.old_value
                        AND earlier.new_value = p.new_value
                        AND (earlier.source_record < p.source_record
                             OR (earlier.source_record = p.source_record
                                 AND earlier.mapping_index < p.mapping_index)
                             OR (earlier.source_record = p.source_record
                                 AND earlier.mapping_index = p.mapping_index
                                 AND earlier.pair_index < p.pair_index))
                  )
                ORDER BY p.source_record, p.mapping_index, p.pair_index
                FETCH FIRST 2 ROWS ONLY
                """, (rs, n) -> new Pair(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4)),
                submissionId, key.propertyKey(), key.oldValue());
        if (pairs.size() < 2) {
            return Optional.empty();
        }
        var first = pairs.get(0);
        var second = pairs.get(1);
        return Optional.of(new Violation(first.sourceRecord(), first.propertyKey(), first.oldValue(), first.newValue(),
            second.sourceRecord(), second.oldValue(), second.newValue()));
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
