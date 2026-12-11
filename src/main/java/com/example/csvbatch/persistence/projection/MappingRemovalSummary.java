package com.example.csvbatch.persistence.projection;

public record MappingRemovalSummary(int mappingIndex, String mappingName,
                                    long dropEmptyRemoved, long distinctRemoved) {
}
