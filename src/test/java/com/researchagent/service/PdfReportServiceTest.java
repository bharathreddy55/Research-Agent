package com.researchagent.service;

import com.researchagent.dto.ReportResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PdfReportServiceTest {

    private PdfReportService pdfReportService;

    @BeforeEach
    void setUp() {
        pdfReportService = new PdfReportService("./target/test-reports");
    }

    @Test
    @DisplayName("Should generate valid non-empty PDF bytes from markdown report")
    void shouldGeneratePdfBytes() {
        ReportResponse report = new ReportResponse();
        report.setId("rep-1");
        report.setRunId("run-101");
        report.setQuery("Commercial state of Solid State Batteries 2026");
        report.setTitle("Research Brief: Solid State Batteries 2026");
        report.setMarkdownContent("""
                # Executive Summary
                Solid state batteries represent a **next-generation energy storage** technology with enhanced safety and energy density [1].

                ## Key Findings
                - Laboratory tests confirmed over 1000 cycles under ambient conditions [1][2].
                - Pilot line production has commenced in automotive supply chains [2].

                ## Citations
                | Citation | Source | Domain | Verbatim Quote |
                |---|---|---|---|
                | [1] | Nature Energy | nature.com | "Solid state cells showed 1000 cycle stability" |
                | [2] | Science Battery Review | science.org | "Pilot manufacturing underway" |
                """);
        report.setConfidenceScore(0.85);
        report.setTotalSources(4);
        report.setVerifiedClaimsCount(3);
        report.setUnverifiedClaimsCount(1);
        report.setCreatedAt(Instant.now());

        byte[] pdfBytes = pdfReportService.generatePdfBytes(report);

        assertThat(pdfBytes).isNotNull();
        assertThat(pdfBytes.length).isGreaterThan(1000);
        // PDF header magic bytes: %PDF-
        assertThat(new String(pdfBytes, 0, 5)).isEqualTo("%PDF-");
    }

    @Test
    @DisplayName("PDF labels quotation checks without presenting a legacy score as factual confidence")
    void shouldBuildStyledXhtml() {
        ReportResponse report = new ReportResponse();
        report.setRunId("run-102");
        report.setTitle("AI in Drug Discovery 2026");
        report.setMarkdownContent("## Discovery Metrics\nAI accelerated target identification by **3x** [1].");
        report.setConfidenceScore(0.92);
        report.setEvidencePolicy("quotation-report-v1");
        report.setTotalSources(6);
        report.setVerifiedClaimsCount(5);
        report.setCreatedAt(Instant.now());

        String xhtml = pdfReportService.buildStyledXhtml(report);

        assertThat(xhtml).contains("AI in Drug Discovery 2026");
        assertThat(xhtml).contains("Quotation origin checked; claim support and source independence unassessed");
        assertThat(xhtml).doesNotContain("92% Verified", "Corroborated Claims:");
        assertThat(xhtml).contains("Discovery Metrics");
        assertThat(xhtml).contains("AI accelerated target identification by <strong>3x</strong>");
    }

    @Test
    void legacyReportDoesNotInheritNewEvidenceAssurance() {
        ReportResponse report = new ReportResponse();
        report.setTitle("Older report");
        report.setMarkdownContent("Saved content");
        report.setConfidenceScore(0.99);
        assertThat(pdfReportService.buildStyledXhtml(report))
                .contains("Legacy report; evidence checks unavailable")
                .doesNotContain("99% Verified");
    }

    @Test
    void oversizedSavedReportIsRejectedBeforeRendering() {
        ReportResponse report = new ReportResponse();
        report.setRunId("oversized-run");
        report.setMarkdownContent("x".repeat(PdfReportService.MAX_MARKDOWN_CHARS + 1));

        assertThatThrownBy(() -> pdfReportService.generatePdfBytes(report))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode().value()).isEqualTo(413));
    }

    @Test
    void unchangedRevisionUsesCacheButChangedContentAndVersionRenderAgain() {
        AtomicInteger renders = new AtomicInteger();
        PdfReportService countingService = new PdfReportService("./target/test-reports") {
            @Override
            String buildStyledXhtml(ReportResponse report) {
                renders.incrementAndGet();
                return super.buildStyledXhtml(report);
            }
        };
        ReportResponse report = new ReportResponse();
        report.setId("saved-report");
        report.setRunId("saved-run");
        report.setVersion(1);
        report.setTitle("Saved report");
        report.setMarkdownContent("Original content");

        byte[] first = countingService.generatePdfBytes(report);
        byte originalFirstByte = first[0];
        first[0] = 0;
        byte[] cached = countingService.generatePdfBytes(report);
        assertThat(cached[0]).isEqualTo(originalFirstByte);
        assertThat(renders).hasValue(1);

        report.setMarkdownContent("Revised content");
        countingService.generatePdfBytes(report);
        report.setVersion(2);
        countingService.generatePdfBytes(report);
        assertThat(renders).hasValue(3);
    }

    @Test
    void concurrentRendersAreLimitedAndSlotsAreReleased() throws Exception {
        CountDownLatch entered = new CountDownLatch(2);
        CountDownLatch proceed = new CountDownLatch(1);
        PdfReportService blockingService = new PdfReportService("./target/test-reports") {
            @Override
            String buildStyledXhtml(ReportResponse report) {
                entered.countDown();
                try {
                    if (!proceed.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Timed out waiting for test");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
                return super.buildStyledXhtml(report);
            }
        };
        ReportResponse report = new ReportResponse();
        report.setRunId("bounded-run");
        report.setTitle("Bounded report");
        report.setMarkdownContent("Small report");

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<byte[]> first = executor.submit(() -> blockingService.generatePdfBytes(report));
            Future<byte[]> second = executor.submit(() -> blockingService.generatePdfBytes(report));
            try {
                assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(() -> blockingService.generatePdfBytes(report))
                        .isInstanceOfSatisfying(ResponseStatusException.class,
                                error -> assertThat(error.getStatusCode().value()).isEqualTo(503));
            } finally {
                proceed.countDown();
            }
            assertThat(first.get(10, TimeUnit.SECONDS).length).isGreaterThan(1000);
            assertThat(second.get(10, TimeUnit.SECONDS).length).isGreaterThan(1000);
        }
        assertThat(pdfReportService.generatePdfBytes(report).length).isGreaterThan(1000);
    }
}
