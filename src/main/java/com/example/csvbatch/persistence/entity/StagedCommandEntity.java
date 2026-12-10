package com.example.csvbatch.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

/**
 * Read-only reporting mapping; large command payload columns are intentionally unmapped.
 */
@Entity(name = "StagedCommand")
@Table(name = "staged_command")
@Immutable
public class StagedCommandEntity {
    @Id
    @Column(name = "command_id")
    private Long id;

    @Column(name = "submission_id", nullable = false, length = 80)
    private String submissionId;

    @Column(name = "source_record", nullable = false)
    private long sourceRecord;

    @Column(name = "mapping_index", nullable = false)
    private int mappingIndex;

    @Column(name = "mapping_name", nullable = false)
    private String mappingName;

    @Column(name = "drop_empty_removed", nullable = false)
    private long dropEmptyRemoved;

    @Column(name = "distinct_removed", nullable = false)
    private long distinctRemoved;

    protected StagedCommandEntity() {
    }
}
