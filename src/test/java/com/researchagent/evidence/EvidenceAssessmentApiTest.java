package com.researchagent.evidence;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.researchagent.dto.ReportResponse;
import com.researchagent.dto.RunResponse;
import com.researchagent.entity.ClaimEntity;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class EvidenceAssessmentApiTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void responseExposesAssessmentWithoutLegacyConfidenceFields() throws Exception {
        ReportResponse current = new ReportResponse();
        current.setEvidencePolicy("quotation-report-v1");
        current.setConfidenceScore(0.95);
        current.setVerifiedClaimsCount(8);
        JsonNode json = mapper.readTree(mapper.writeValueAsString(current));
        assertThat(json.path("evidenceAssessment").asText()).isEqualTo("QUOTATION_ORIGIN_ONLY");
        assertThat(json.has("confidenceScore")).isFalse();
        assertThat(json.has("verifiedClaimsCount")).isFalse();

        ReportResponse legacy = new ReportResponse();
        assertThat(mapper.readTree(mapper.writeValueAsString(legacy)).path("evidenceAssessment").asText())
                .isEqualTo("LEGACY_UNASSESSED");

        RunResponse run = new RunResponse();
        run.setConfidenceScore(0.95);
        assertThat(mapper.readTree(mapper.writeValueAsString(run)).has("confidenceScore")).isFalse();
    }

    @Test
    void claimResponseDoesNotExportLegacyVerifiedStatusAsEvidenceVerdict() throws Exception {
        ClaimEntity legacy = new ClaimEntity();
        legacy.setStatus("VERIFIED");
        JsonNode oldJson = mapper.readTree(mapper.writeValueAsString(legacy));
        assertThat(oldJson.path("assessmentStatus").asText()).isEqualTo("LEGACY_UNASSESSED");
        assertThat(oldJson.has("status")).isFalse();

        ClaimEntity current = new ClaimEntity();
        current.setStatus("UNVERIFIED");
        current.setQuoteMatchStatus("EXACT");
        current.setQuoteNormalizationVersion("literal-whitespace-v1");
        current.setEvidenceSnapshotId("snapshot");
        current.setEvidenceContentHash("hash");
        current.setSourceUrl("https://example.org");
        current.setQuoteStart(0);
        current.setQuoteEnd(5);
        JsonNode currentJson = mapper.readTree(mapper.writeValueAsString(current));
        assertThat(currentJson.path("assessmentStatus").asText()).isEqualTo("QUOTATION_ORIGIN_ONLY");
    }
}
