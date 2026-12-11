package com.example.csvbatch.normalization;

import java.util.List;

public record Command(long sourceRecord, int mappingIndex, String mappingName,
                      List<String> oldIdValues, String newIdValue, String metadataToUpdate,
                      long dropEmptyRemoved, long distinctRemoved) {
    public Command {
        oldIdValues = List.copyOf(oldIdValues);
    }

    public Command(long sourceRecord, int mappingIndex, String mappingName,
                   List<String> oldIdValues, String newIdValue, String metadataToUpdate) {
        this(sourceRecord, mappingIndex, mappingName, oldIdValues, newIdValue, metadataToUpdate, 0, 0);
    }
}
