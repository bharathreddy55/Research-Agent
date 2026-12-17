package com.researchagent.controller;

import com.researchagent.dto.*;
import com.researchagent.entity.ClaimEntity;
import com.researchagent.entity.SourceEntity;
import com.researchagent.service.PdfReportService;
import com.researchagent.service.RedisSseBridgeService;
import com.researchagent.service.RunService;
import com.researchagent.security.CurrentUser;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

@RestController
@RequestMapping("/api/runs")
public class RunController {

    private final RunService runService;
    private final RedisSseBridgeService sseBridgeService;
    private final PdfReportService pdfReportService;

    public RunController(
            RunService runService,
            RedisSseBridgeService sseBridgeService,
            PdfReportService pdfReportService) {
        this.runService = runService;
        this.sseBridgeService = sseBridgeService;
        this.pdfReportService = pdfReportService;
    }

    /**
     * POST /api/runs
     * Enqueues a new research job.
     */
    @PostMapping
    public ResponseEntity<RunResponse> createRun(
            @Valid @RequestBody CreateRunRequest request) {
        RunResponse response = runService.createAndEnqueueRun(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * GET /api/runs
     * Lists past research runs with pagination.
     */
    @GetMapping
    public ResponseEntity<List<RunResponse>> listRuns(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(runService.listRuns(page, size));
    }

    /**
     * GET /api/runs/{id}
     * Retrieves run metadata, status, cost, and tokens.
     */
    @GetMapping("/{id}")
    public ResponseEntity<RunResponse> getRun(@PathVariable String id) {
        return ResponseEntity.ok(runService.getRun(id));
    }

    /**
     * GET /api/runs/{id}/stream
     * Server-Sent Events endpoint streaming live agent thought and progress events.
     */
    @GetMapping(value = "/{id}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamRunEvents(@PathVariable String id, HttpSession session,
                                     @RequestParam(required = false) String after) {
        runService.assertOwnership(id);
        long cursor = 0;
        if (after != null) {
            if (!after.matches("0|[1-9][0-9]{0,18}"))
                throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid event cursor");
            try { cursor = Long.parseLong(after); }
            catch (NumberFormatException ex) {
                throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid event cursor");
            }
        }
        return sseBridgeService.registerClient(id, session, CurrentUser.requireId(), cursor);
    }

    /**
     * POST /api/runs/{id}/cancel
     * Requests cooperative cancellation; an already-started call may still finish.
     */
    @PostMapping("/{id}/cancel")
    public ResponseEntity<RunResponse> cancelRun(@PathVariable String id) {
        return ResponseEntity.ok(runService.cancelRun(id));
    }

    /**
     * GET /api/runs/{id}/report
     * Returns saved Markdown, evidence assessment, and the preceding revision if present.
     */
    @GetMapping("/{id}/report")
    public ResponseEntity<ReportResponse> getReport(@PathVariable String id,
                                                     @RequestParam(required = false) Integer version) {
        return ResponseEntity.ok(runService.getReport(id, version));
    }

    /** Lists the saved report versions available to the signed-in run owner. */
    @GetMapping("/{id}/report/versions")
    public ResponseEntity<List<Integer>> listReportVersions(@PathVariable String id) {
        return ResponseEntity.ok(runService.listReportVersions(id));
    }

    /**
     * GET /api/runs/{id}/trace
     * Returns full step-by-step trace with prompt, LLM response, tokens, and duration.
     */
    @GetMapping("/{id}/trace")
    public ResponseEntity<List<StepResponse>> getTrace(@PathVariable String id) {
        return ResponseEntity.ok(runService.getSteps(id));
    }

    /**
     * GET /api/runs/{id}/sources
     * Returns discovered candidate web sources and extracted content status.
     */
    @GetMapping("/{id}/sources")
    public ResponseEntity<List<SourceEntity>> getSources(@PathVariable String id) {
        return ResponseEntity.ok(runService.getSources(id));
    }

    /**
     * GET /api/runs/{id}/claims
     * Returns candidate claims, quotation evidence, and source-family uncertainty.
     */
    @GetMapping("/{id}/claims")
    public ResponseEntity<List<ClaimEntity>> getClaims(@PathVariable String id) {
        return ResponseEntity.ok(runService.getClaims(id));
    }

    /**
     * GET /api/runs/{id}/pdf
     * Generates and downloads a publication-grade PDF report.
     */
    @GetMapping("/{id}/pdf")
    public ResponseEntity<byte[]> downloadPdf(@PathVariable String id,
                                              @RequestParam(required = false) Integer version) {
        ReportResponse report = runService.getReport(id, version);
        byte[] pdfBytes = pdfReportService.generatePdfBytes(report);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PDF);
        headers.setContentDispositionFormData("inline", "research-brief-" + id + "-v" + report.getVersion() + ".pdf");
        headers.setContentLength(pdfBytes.length);

        return new ResponseEntity<>(pdfBytes, headers, HttpStatus.OK);
    }
}
