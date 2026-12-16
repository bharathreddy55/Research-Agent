package com.researchagent.eval;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.researchagent.evidence.EvidenceValidator;
import com.researchagent.evidence.GroundedReportRenderer;
import com.researchagent.evidence.QuoteEvidence;
import com.researchagent.evidence.ReportDraft;
import com.researchagent.evidence.ReportDraftCodec;
import com.researchagent.model.Claim;
import com.researchagent.model.Source;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Evaluates saved synthetic outputs; it does not estimate real-model accuracy. */
class SavedFixtureEvaluationTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void savedExamplesExposeDifferentQualityFailureModes() throws Exception {
        JsonNode dataset = mapper.readTree(Files.readString(Path.of("evaluation/v1/cases.json")));
        assertThat(dataset.path("datasetVersion").asText()).isEqualTo("fixture-v1");
        assertThat(dataset.path("cases").isArray()).isTrue();
        Set<String> ids = new HashSet<>();
        int cases = 0, quoteMatched = 0, citationValid = 0, selectionMatched = 0;
        int renderedSupported = 0, renderedUnsupported = 0, renderedUnclear = 0, uncertaintyShown = 0;

        for (JsonNode item : dataset.path("cases")) {
            String id = required(item, "id");
            assertThat(ids.add(id)).as("unique case ID").isTrue();
            assertThat(required(item, "question")).isNotBlank();
            JsonNode snapshot = item.path("sourceSnapshot"), candidate = item.path("candidate");
            String sourceText = required(snapshot, "text"), sourceUrl = required(snapshot, "url");
            String quote = required(candidate, "quote"), claimId = required(candidate, "id");
            String label = required(candidate, "supportLabel");
            assertThat(label).isIn("SUPPORTED", "UNSUPPORTED", "UNCLEAR");
            assertThat(required(candidate, "labelRationale")).isNotBlank();
            assertThat(required(candidate, "statement")).isNotBlank();
            assertThat(item.path("expectedFindingIds").isArray()).isTrue();

            var prepared = new EvidenceValidator().prepare(sourceText);
            var match = prepared.match(quote);
            assertThat(match.accepted()).as("saved quote outcome for %s", id)
                    .isEqualTo(!id.equals("altered-number"));
            if (match.accepted()) quoteMatched++;
            Source source = Source.builder().id(1).runId(id).url(sourceUrl).content(sourceText)
                    .contentHash(prepared.contentHash()).fetchedOk(true).build();
            source.setSnapshotId(required(snapshot, "snapshotId"));
            Claim claim = Claim.builder().id(claimId).runId(id).sourceId(1).sourceUrl(sourceUrl)
                    .statement(candidate.path("statement").asText())
                    .exactQuote(match.accepted() ? match.originalQuote() : quote).build();
            if (match.accepted()) claim.setQuoteEvidence(new QuoteEvidence(source.getSnapshotId(), source.getContentHash(),
                    sourceUrl, match.start(), match.end(), match.status(), EvidenceValidator.VERSION, quote));

            ReportDraft draft = new ReportDraftCodec().parse(mapper.writeValueAsString(item.path("generatedDraft")), false);
            List<String> expected = mapper.convertValue(item.path("expectedFindingIds"),
                    new com.fasterxml.jackson.core.type.TypeReference<List<String>>() {});
            if (draft.findingClaimIds().equals(expected)) selectionMatched++;
            try {
                var report = new GroundedReportRenderer().render(id, draft, List.of(claim), List.of(source));
                citationValid++;
                if (!draft.findingClaimIds().isEmpty()) {
                    assertThat(draft.findingClaimIds()).containsExactly(claimId);
                    assertThat(report.references()).hasSize(1);
                    assertThat(report.references().getFirst().supportAssessment()).isEqualTo("QUOTATION_ONLY");
                    if (report.markdown().contains("Unassessed interpretation")
                            && report.markdown().contains("Claim support and source independence remain unconfirmed"))
                        uncertaintyShown++;
                    switch (label) {
                        case "SUPPORTED" -> renderedSupported++;
                        case "UNSUPPORTED" -> renderedUnsupported++;
                        case "UNCLEAR" -> renderedUnclear++;
                        default -> throw new IllegalStateException(label);
                    }
                }
            } catch (IllegalArgumentException rejected) {
                assertThat(id).as("only deliberately invalid fixture outputs may be rejected")
                        .isIn("altered-number", "invented-citation-id");
                assertThat(rejected).hasMessageContaining("Report references a claim without validated source evidence: "
                        + (id.equals("invented-citation-id") ? "missing" : claimId));
            }
            cases++;
        }

        assertThat(cases).isEqualTo(7);
        assertThat(quoteMatched).isEqualTo(6);
        assertThat(citationValid).isEqualTo(5);
        assertThat(selectionMatched).isEqualTo(2);
        assertThat(renderedSupported).isEqualTo(1);
        assertThat(renderedUnsupported).isEqualTo(1);
        assertThat(renderedUnclear).isEqualTo(1);
        assertThat(uncertaintyShown).isEqualTo(3);
        System.out.printf("fixture-v1: cases=%d quote-matched=%d citation-valid=%d selection-matched=%d "
                        + "rendered-support-labels=%d/%d/%d uncertainty-shown=%d%n",
                cases, quoteMatched, citationValid, selectionMatched, renderedSupported,
                renderedUnsupported, renderedUnclear, uncertaintyShown);
    }

    private static String required(JsonNode node, String field) {
        JsonNode value = node.path(field);
        assertThat(value.isTextual()).as("required text field %s", field).isTrue();
        assertThat(value.asText()).as("nonempty field %s", field).isNotBlank();
        return value.asText();
    }
}
