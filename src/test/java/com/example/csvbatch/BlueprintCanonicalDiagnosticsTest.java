package com.example.csvbatch;

import com.example.csvbatch.execution.Artifacts;
import com.example.csvbatch.execution.CanonicalReader;
import com.example.csvbatch.normalization.CanonicalCodec;
import com.example.csvbatch.normalization.Command;
import com.example.csvbatch.persistence.repository.StagedCommandExportRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.infrastructure.item.ExecutionContext;
import org.springframework.batch.infrastructure.item.ItemStreamException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BlueprintCanonicalDiagnosticsTest {
    @TempDir
    Path temp;

    private static AppProperties config(Path work) {
        return new AppProperties(false, work, 2, 128, 8192, 65536, 100, 16, 10000, 30, 3,
                "business_record", Map.of("customerId", new AppProperties.Property("customer_id", 64)));
    }

    @Test
    void canonicalOpeningReportsEveryFailureAndPrecedence() throws Exception {
        Path canonical = temp.resolve("canonical.csv");
        Path provenance = temp.resolve("provenance.csv");
        Files.writeString(canonical, CanonicalCodec.HEADER + "\n[] ,900,customerId\n");
        Files.writeString(provenance, "provenance\n");
        String ch = Artifacts.sha256(canonical);
        String ph = Artifacts.sha256(provenance);
        opening("{\"formatVersion\":2,\"submissionId\":\"other\",\"canonicalSha256\":\"bad\",\"provenanceSha256\":\"bad\",\"ready\":false}", "format version is wrong");
        opening("{\"formatVersion\":1,\"submissionId\":\"other\",\"canonicalSha256\":\"bad\",\"provenanceSha256\":\"bad\",\"ready\":false}", "manifest is not marked ready");
        opening("{\"formatVersion\":1,\"submissionId\":\"other\",\"canonicalSha256\":\"bad\",\"provenanceSha256\":\"bad\",\"ready\":true}", "artifact belongs to another submission");
        opening("{\"formatVersion\":1,\"submissionId\":\"submission\",\"canonicalSha256\":\"bad\",\"provenanceSha256\":\"" + ph + "\",\"ready\":true}", "canonical.csv checksum does not match");
        opening("{\"formatVersion\":1,\"submissionId\":\"submission\",\"canonicalSha256\":\"" + ch + "\",\"provenanceSha256\":\"bad\",\"ready\":true}", "provenance.csv checksum does not match");
    }

    private void opening(String manifest, String reason) throws Exception {
        Files.writeString(temp.resolve("manifest.json"), manifest);
        assertThatThrownBy(() -> new CanonicalReader(temp, "submission", true, config(temp)).open(new ExecutionContext()))
                .isInstanceOf(ItemStreamException.class)
                .hasMessage("Cannot open canonical artifact: " + reason);
    }

    @Test
    void invalidCanonicalCommandsHaveRecordContextAndPreserveCodecReason() throws Exception {
        String[] jsons = {"[\"\"]", "[\"" + "x".repeat(65) + "\"]", "null"};
        for (String json : jsons) {
            Path canonical = temp.resolve("canonical.csv");
            Path provenance = temp.resolve("provenance.csv");
            Files.writeString(canonical, CanonicalCodec.HEADER + "\n" + CanonicalCodec.field(json) + ",900,customerId\n");
            Files.writeString(provenance, "provenance\n");
            Files.writeString(temp.resolve("manifest.json"), "{\"formatVersion\":1,\"submissionId\":\"submission\",\"canonicalSha256\":\"" + Artifacts.sha256(canonical) + "\",\"provenanceSha256\":\"" + Artifacts.sha256(provenance) + "\",\"ready\":true}");
            var reader = new CanonicalReader(temp, "submission", true, config(temp));
            reader.open(new ExecutionContext());
            String reason = json.equals("null") ? codecReason(json) : "ID is blank, contains NUL, or exceeds property max-length 64";
            assertThatThrownBy(reader::read).isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Canonical record 1: " + reason);
            reader.close();
        }
    }

    private String codecReason(String json) {
        try {
            CanonicalCodec.oldValues(json);
            throw new AssertionError("expected codec failure");
        } catch (RuntimeException ex) {
            return ex.getMessage();
        }
    }

    @Test
    void mappingValidationReportsBlankAndOversizedIds() {
        assertThatThrownBy(() -> com.example.csvbatch.blueprint.MappingPlan.validate(java.util.List.of(""), "next", "customerId", config(temp)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("ID is blank, contains NUL, or exceeds property max-length 64");
        assertThatThrownBy(() -> com.example.csvbatch.blueprint.MappingPlan.validate(java.util.List.of("x".repeat(65)), "next", "customerId", config(temp)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("ID is blank, contains NUL, or exceeds property max-length 64");
    }

    @Test
    void artifactPublishedByExporterRemainsAccepted() throws Exception {
        var repository = mock(StagedCommandExportRepository.class);
        var command = new Command(7, 0, "mapping", java.util.List.of("101"), "900", "customerId", 0, 0);
        when(repository.findExportBatch(anyString(), anyLong())).thenReturn(
                java.util.List.of(new StagedCommandExportRepository.ExportRow(7, command)), java.util.List.of());
        new Artifacts(repository).publish("submission", temp);
        var reader = new CanonicalReader(temp, "submission", true, config(temp));
        reader.open(new ExecutionContext());
        assertThat(reader.read().oldIdValues()).containsExactly("101");
        reader.close();
    }

    @Test
    void normalPublishedArtifactRemainsAccepted() throws Exception {
        Path canonical = temp.resolve("canonical.csv");
        Path provenance = temp.resolve("provenance.csv");
        Files.writeString(canonical, CanonicalCodec.HEADER + "\n" + CanonicalCodec.field("[\"101\"]") + ",900,customerId\n");
        Files.writeString(provenance, "provenance\n");
        Files.writeString(temp.resolve("manifest.json"), "{\"formatVersion\":1,\"submissionId\":\"submission\",\"canonicalSha256\":\"" + Artifacts.sha256(canonical) + "\",\"provenanceSha256\":\"" + Artifacts.sha256(provenance) + "\",\"ready\":true}");
        var reader = new CanonicalReader(temp, "submission", true, config(temp));
        reader.open(new ExecutionContext());
        assertThat(reader.read().oldIdValues()).containsExactly("101");
        reader.close();
    }

    @Test
    void overLimitOldIdCommandIncludesCanonicalRecordNumber() throws Exception {
        String ids = CanonicalCodec.json(java.util.stream.IntStream.range(0, 101).mapToObj(Integer::toString).toList());
        Path canonical = temp.resolve("canonical.csv");
        Path provenance = temp.resolve("provenance.csv");
        Files.writeString(canonical, CanonicalCodec.HEADER + "\n" + CanonicalCodec.field(ids) + ",900,customerId\n");
        Files.writeString(provenance, "provenance\n");
        Files.writeString(temp.resolve("manifest.json"), "{\"formatVersion\":1,\"submissionId\":\"submission\",\"canonicalSha256\":\"" + Artifacts.sha256(canonical) + "\",\"provenanceSha256\":\"" + Artifacts.sha256(provenance) + "\",\"ready\":true}");
        var reader = new CanonicalReader(temp, "submission", true, config(temp));
        reader.open(new ExecutionContext());
        assertThatThrownBy(reader::read).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Canonical record 1: Old values must contain 1..100 IDs");
        reader.close();
    }

    @Test
    void nonStringOldIdCommandIncludesCanonicalRecordNumberAndCodecReason() throws Exception {
        String ids = "[\"101\",42]";
        Path canonical = temp.resolve("canonical.csv");
        Path provenance = temp.resolve("provenance.csv");
        Files.writeString(canonical, CanonicalCodec.HEADER + "\n" + CanonicalCodec.field(ids) + ",900,customerId\n");
        Files.writeString(provenance, "provenance\n");
        Files.writeString(temp.resolve("manifest.json"), "{\"formatVersion\":1,\"submissionId\":\"submission\",\"canonicalSha256\":\"" + Artifacts.sha256(canonical) + "\",\"provenanceSha256\":\"" + Artifacts.sha256(provenance) + "\",\"ready\":true}");
        var reader = new CanonicalReader(temp, "submission", true, config(temp));
        reader.open(new ExecutionContext());
        assertThatThrownBy(reader::read).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Canonical record 1: Every old ID must be a JSON string");
        reader.close();
    }
}
