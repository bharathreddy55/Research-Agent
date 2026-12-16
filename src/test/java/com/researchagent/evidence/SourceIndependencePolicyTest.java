package com.researchagent.evidence;

import com.researchagent.model.Claim;
import com.researchagent.model.Source;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class SourceIndependencePolicyTest {
    @Test
    void subdomainsShareOneRegistrableDomainFamily() {
        Source first = source(1, "https://a.example.co.uk/a", "First article reports 100 cycles.");
        Source second = source(2, "https://b.example.co.uk/b", "Second article reports 120 cycles.");

        new SourceIndependencePolicy(Map.of()).assess(List.of(first, second));

        assertThat(first.getProvenance().registrableDomain()).isEqualTo("example.co.uk");
        assertThat(second.getProvenance().evidenceFamilyId()).isEqualTo(first.getProvenance().evidenceFamilyId());
    }

    @Test
    void configuredPublisherAndCopiedTextEachCollapseCandidateFamilies() {
        Source publisherA = source(1, "https://daily.example.com/a", "Daily article reports 100 cycles.");
        Source publisherB = source(2, "https://wire.example.net/b", "Wire article reports 120 cycles.");
        new SourceIndependencePolicy(Map.of("example.com", "publisher-one", "example.net", "publisher-one"))
                .assess(List.of(publisherA, publisherB));
        assertThat(publisherB.getProvenance().evidenceFamilyId()).isEqualTo(publisherA.getProvenance().evidenceFamilyId());

        Source copyA = source(3, "https://journal.example.org/a", "Identical report says 100 cycles.");
        Source copyB = source(4, "https://news.example.edu/b", "Identical report says 100 cycles.");
        new SourceIndependencePolicy(Map.of()).assess(List.of(copyA, copyB));
        assertThat(copyB.getProvenance().evidenceFamilyId()).isEqualTo(copyA.getProvenance().evidenceFamilyId());
    }

    @Test
    void distinctFamiliesAreCandidatesAndForgedQuoteProvenanceIsRejected() {
        Source first = source(1, "https://journal.example.org/a", "The study observed 100 cycles.");
        Source second = source(2, "https://news.example.edu/b", "A second report observed 100 cycles.");
        SourceIndependencePolicy.Assessment assessment = new SourceIndependencePolicy(Map.of())
                .assess(List.of(first, second));
        assertThat(first.getProvenance().evidenceFamilyId()).isNotEqualTo(second.getProvenance().evidenceFamilyId());

        Claim grounded = claim(first, "observed 100 cycles.");
        assertThat(assessment.sourceFor(grounded)).isSameAs(first);
        grounded.setExactQuote("observed 1000 cycles.");
        assertThat(assessment.sourceFor(grounded)).isNull();
    }

    private static Source source(int id, String url, String text) {
        Source source = Source.builder().id(id).runId("run").url(url).content(text)
                .contentHash(new EvidenceValidator().prepare(text).contentHash()).fetchedOk(true).build();
        source.setSnapshotId(UUID.randomUUID().toString());
        return source;
    }

    private static Claim claim(Source source, String quote) {
        EvidenceValidator.Match match = new EvidenceValidator().prepare(source.getContent()).match(quote);
        Claim claim = Claim.builder().id("claim-" + source.getId()).runId("run").sourceId(source.getId())
                .sourceUrl(source.getUrl()).statement("Candidate interpretation").exactQuote(match.originalQuote()).build();
        claim.setQuoteEvidence(new QuoteEvidence(source.getSnapshotId(), source.getContentHash(), source.getUrl(),
                match.start(), match.end(), match.status(), EvidenceValidator.VERSION, quote));
        return claim;
    }
}
