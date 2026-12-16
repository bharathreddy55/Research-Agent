package com.researchagent.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.researchagent.llm.LlmService;
import com.researchagent.evidence.EvidenceValidator;
import com.researchagent.evidence.QuoteEvidence;
import com.researchagent.evidence.SourceIndependencePolicy;
import com.researchagent.model.Claim;
import com.researchagent.model.ClaimStatus;
import com.researchagent.model.Source;
import com.researchagent.tools.CostTracker;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class VerifierAgentTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("Different domains alone do not prove claim support or independence")
    void shouldNotVerifyClaimsFromDomainsAlone() {
        Claim claimA = Claim.builder()
                .id("c1")
                .statement("Silicon anodes expanded cycle life to 1000 cycles.")
                .exactQuote("demonstrated 1000 cycle stability")
                .sourceId(1)
                .sourceUrl("https://nature.com/art1")
                .sourceDomain("nature.com")
                .status(ClaimStatus.UNVERIFIED)
                .build();
        claimA.getSupportingDomains().add("nature.com");
        claimA.getSupportingSourceIds().add(1);

        Claim claimB = Claim.builder()
                .id("c2")
                .statement("Silicon anode cells achieved 1000 cycles.")
                .exactQuote("cells survived over 1000 full recharge cycles")
                .sourceId(2)
                .sourceUrl("https://sciencedirect.com/art2")
                .sourceDomain("sciencedirect.com")
                .status(ClaimStatus.UNVERIFIED)
                .build();
        claimB.getSupportingDomains().add("sciencedirect.com");
        claimB.getSupportingSourceIds().add(2);

        String clusterJson = """
        {
          "clusters": [
            {
              "primaryClaimIndex": 0,
              "corroboratingIndices": [1],
              "isContradiction": false,
              "contradictionReason": ""
            }
          ]
        }
        """;

        LlmService stubLlmService = new LlmService("mock", "", "gemini-1.5-flash", "", "", 0.2, new CostTracker()) {
            @Override
            public LlmCallResult generate(String systemPrompt, String userPrompt) {
                return LlmCallResult.builder()
                        .content(clusterJson)
                        .tokensIn(100)
                        .tokensOut(50)
                        .costPaise(1)
                        .build();
            }
        };

        VerifierAgent verifierAgent = new VerifierAgent(stubLlmService, objectMapper);
        VerifierAgent.VerifierResult result = verifierAgent.verifyClaims("run-1", 1, List.of(claimA, claimB), null);

        assertThat(result.getVerifiedClaims()).isEmpty();
        assertThat(result.getUnverifiedClaims()).hasSize(2);
        assertThat(claimA.getStatus()).isEqualTo(ClaimStatus.UNVERIFIED);
        assertThat(claimA.getIndependenceStatus()).isEqualTo("MISSING_PROVENANCE");
        assertThat(claimA.getSupportingDomains()).isEmpty();
    }

    @Test
    @DisplayName("Should keep claim as UNVERIFIED if multiple mentions are from the SAME domain")
    void shouldRemainUnverifiedIfSameDomainTwice() {
        Claim claim1 = Claim.builder()
                .id("c1")
                .statement("New battery chemistry was discovered.")
                .exactQuote("We found a new compound")
                .sourceId(1)
                .sourceUrl("https://techblog.com/page1")
                .sourceDomain("techblog.com")
                .status(ClaimStatus.UNVERIFIED)
                .build();
        claim1.getSupportingDomains().add("techblog.com");

        Claim claim2 = Claim.builder()
                .id("c2")
                .statement("Our researchers discovered a compound.")
                .exactQuote("Our lab identified this compound")
                .sourceId(2)
                .sourceUrl("https://techblog.com/page2")
                .sourceDomain("techblog.com")
                .status(ClaimStatus.UNVERIFIED)
                .build();
        claim2.getSupportingDomains().add("techblog.com");

        String clusterJson = """
        {
          "clusters": [
            {
              "primaryClaimIndex": 0,
              "corroboratingIndices": [1],
              "isContradiction": false,
              "contradictionReason": ""
            }
          ]
        }
        """;

        LlmService stubLlmService = new LlmService("mock", "", "gemini-1.5-flash", "", "", 0.2, new CostTracker()) {
            @Override
            public LlmCallResult generate(String systemPrompt, String userPrompt) {
                return LlmCallResult.builder()
                        .content(clusterJson)
                        .tokensIn(100)
                        .tokensOut(50)
                        .costPaise(1)
                        .build();
            }
        };

        VerifierAgent verifierAgent = new VerifierAgent(stubLlmService, objectMapper);
        VerifierAgent.VerifierResult result = verifierAgent.verifyClaims("run-2", 1, List.of(claim1, claim2), null);

        // Even though clustered together, supportingDomains size is only 1 ("techblog.com")
        assertThat(result.getVerifiedClaims()).isEmpty();
        assertThat(result.getUnverifiedClaims()).hasSize(2);
        assertThat(claim1.getStatus()).isEqualTo(ClaimStatus.UNVERIFIED);
    }

    @Test
    void validCandidateLinksStillRequireIndependentSupportAssessment() {
        Source first = source(1, "https://example.org/a", "First report states 100 cycles.");
        Source second = source(2, "https://example.net/b", "Second report states 100 cycles.");
        Claim claimA = groundedClaim(first);
        Claim claimB = groundedClaim(second);
        String links = "{\"clusters\":[{\"primaryClaimIndex\":0,\"corroboratingIndices\":[1],\"isContradiction\":false,\"contradictionReason\":\"\"}]}";
        LlmService llm = new LlmService("mock", "", "", "", "", 0.2, new CostTracker()) {
            @Override public LlmCallResult generate(String systemPrompt, String userPrompt) {
                return LlmCallResult.builder().content(links).build();
            }
        };

        var distinct = new VerifierAgent(llm, objectMapper, new SourceIndependencePolicy(Map.of()))
                .verifyClaims("run", 1, List.of(claimA, claimB), List.of(first, second), null);
        assertThat(distinct.getVerifiedClaims()).isEmpty();
        assertThat(distinct.getUnverifiedClaims()).hasSize(2);
        assertThat(claimA.getSupportingSourceIds()).containsExactlyInAnyOrder(1, 2);
        assertThat(claimA.getEvidenceFamilyCount()).isEqualTo(2);
        assertThat(claimA.getIndependenceStatus()).isEqualTo("INDEPENDENCE_UNCONFIRMED");

        var sharedPublisher = new VerifierAgent(llm, objectMapper,
                new SourceIndependencePolicy(Map.of("example.org", "publisher-one", "example.net", "publisher-one")))
                .verifyClaims("run", 2, List.of(claimA, claimB), List.of(first, second), null);
        assertThat(sharedPublisher.getVerifiedClaims()).isEmpty();
        assertThat(claimA.getEvidenceFamilyCount()).isEqualTo(1);
        assertThat(claimA.getIndependenceStatus()).isEqualTo("SINGLE_EVIDENCE_FAMILY");
    }

    private static Source source(int id, String url, String content) {
        Source source = Source.builder().id(id).runId("run").url(url).content(content)
                .contentHash(new EvidenceValidator().prepare(content).contentHash()).fetchedOk(true).build();
        source.setSnapshotId(UUID.randomUUID().toString());
        return source;
    }

    private static Claim groundedClaim(Source source) {
        String quote = "states 100 cycles.";
        var match = new EvidenceValidator().prepare(source.getContent()).match(quote);
        Claim claim = Claim.builder().id("claim-" + source.getId()).runId("run").sourceId(source.getId())
                .sourceUrl(source.getUrl()).statement("Candidate: the device reaches 100 cycles")
                .exactQuote(match.originalQuote()).status(ClaimStatus.UNVERIFIED).build();
        claim.setQuoteEvidence(new QuoteEvidence(source.getSnapshotId(), source.getContentHash(), source.getUrl(),
                match.start(), match.end(), match.status(), EvidenceValidator.VERSION, quote));
        return claim;
    }
}
