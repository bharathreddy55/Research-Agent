package com.researchagent.service;

import com.researchagent.dto.*;
import com.researchagent.entity.*;
import com.researchagent.event.RedisEventPublisher;
import com.researchagent.model.AgentType;
import com.researchagent.model.RunStatus;
import com.researchagent.producer.ResearchJobProducer;
import com.researchagent.repository.*;
import com.researchagent.security.CurrentUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class RunService {

    private static final Logger log = LoggerFactory.getLogger(RunService.class);

    private final RunRepository runRepository;
    private final StepRepository stepRepository;
    private final SourceRepository sourceRepository;
    private final ClaimRepository claimRepository;
    private final ReportRepository reportRepository;
    private final RunPersistenceService persistenceService;
    private final ResearchJobProducer jobProducer;
    private final RateLimiterService rateLimiterService;
    private final RedisEventPublisher eventPublisher;

    public RunService(
            RunRepository runRepository,
            StepRepository stepRepository,
            SourceRepository sourceRepository,
            ClaimRepository claimRepository,
            ReportRepository reportRepository,
            RunPersistenceService persistenceService,
            ResearchJobProducer jobProducer,
            RateLimiterService rateLimiterService,
            RedisEventPublisher eventPublisher) {
        this.runRepository = runRepository;
        this.stepRepository = stepRepository;
        this.sourceRepository = sourceRepository;
        this.claimRepository = claimRepository;
        this.reportRepository = reportRepository;
        this.persistenceService = persistenceService;
        this.jobProducer = jobProducer;
        this.rateLimiterService = rateLimiterService;
        this.eventPublisher = eventPublisher;
    }

    /**
     * Creates a run and its durable publication intent after rate limit verification.
     */
    @Transactional
    public RunResponse createAndEnqueueRun(CreateRunRequest request) {
        String effectiveUserId = CurrentUser.requireId();

        if (!rateLimiterService.allowRun(effectiveUserId)) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "Too many concurrent active runs. Please wait for an existing run to complete.");
        }

        String runId = UUID.randomUUID().toString();
        long budgetCap = request.getBudgetCapPaise() > 0 ? request.getBudgetCapPaise() : 1500;
        String depth = request.getDepth() != null ? request.getDepth().toUpperCase() : "STANDARD";

        persistenceService.createRun(runId, effectiveUserId, request.getQuery(), depth, budgetCap);
        jobProducer.enqueueJob(runId, effectiveUserId, request.getQuery(), depth, budgetCap);

        log.info("Created run {} with durable publication intent", runId);
        return getRun(runId);
    }

    /**
     * Fetches details of a specific run.
     */
    @Transactional(readOnly = true)
    public RunResponse getRun(String runId) {
        RunEntity entity = requireOwnedRun(runId);

        RunResponse response = mapToRunResponse(entity);
        reportRepository.findTopByRunIdOrderByVersionDesc(runId)
                .ifPresent(r -> response.setConfidenceScore(r.getConfidenceScore()));

        return response;
    }

    /**
     * Lists runs with pagination.
     */
    @Transactional(readOnly = true)
    public List<RunResponse> listRuns(int page, int size) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)),
                Sort.by(Sort.Order.desc("startedAt"), Sort.Order.desc("id")));
        Page<RunEntity> runPage = runRepository.findByUserId(CurrentUser.requireId(), pageable);
        return runPage.stream().map(this::mapToRunResponse).collect(Collectors.toList());
    }

    /**
     * Cancels an active run.
     */
    @Transactional
    public RunResponse cancelRun(String runId) {
        String userId = CurrentUser.requireId();
        RunEntity run = runRepository.findByIdForUpdate(runId)
                .filter(entity -> userId.equals(entity.getUserId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Run not found"));

        if ("COMPLETED".equalsIgnoreCase(run.getStatus()) || "FAILED".equalsIgnoreCase(run.getStatus())
                || "CANCELLED".equalsIgnoreCase(run.getStatus())) {
            log.info("Run {} already finished with status {}", runId, run.getStatus());
            return mapToRunResponse(run);
        }

        run.setStatus(RunStatus.CANCELLED.name());
        run.setFinishedAt(Instant.now());
        run.setFailureReason("User requested cancellation");
        runRepository.save(run);

        Runnable notifyCancellation = () -> eventPublisher.onEvent(runId, RunStatus.CANCELLED, AgentType.SYSTEM,
                "Cancellation requested. An already-started provider call may finish and incur a charge; no further operations will start after the worker observes cancellation.",
                run.getTokensIn(), run.getTokensOut(), run.getCostPaise());
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { notifyCancellation.run(); }
            });
        } else {
            notifyCancellation.run();
        }

        log.info("Cancelled run {}", runId);
        return mapToRunResponse(run);
    }

    /** Retrieves the latest stored report revision for an owned run. */
    @Transactional(readOnly = true)
    public ReportResponse getReport(String runId) {
        return getReport(runId, null);
    }

    /** Lists only saved revision numbers for an owned run, including legacy gaps. */
    @Transactional(readOnly = true)
    public List<Integer> listReportVersions(String runId) {
        requireOwnedRun(runId);
        return reportRepository.findByRunIdOrderByVersionDesc(runId).stream()
                .map(ReportEntity::getVersion).toList();
    }

    /** Retrieves a specific revision, or the latest when version is absent. */
    @Transactional(readOnly = true)
    public ReportResponse getReport(String runId, Integer version) {
        requireOwnedRun(runId);
        List<ReportEntity> reports = reportRepository.findByRunIdOrderByVersionDesc(runId);
        if (reports.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No report found for run id: " + runId);
        }

        int index = 0;
        if (version != null) {
            if (version < 1) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Version must be positive");
            index = -1;
            for (int i = 0; i < reports.size(); i++) {
                if (reports.get(i).getVersion() == version) { index = i; break; }
            }
            if (index < 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Report version not found");
        }
        ReportResponse response = mapToReportResponse(reports.get(index));
        if (index + 1 < reports.size()) {
            response.setPreviousDraftContent(reports.get(index + 1).getMarkdownContent());
        }
        return response;
    }

    /**
     * Retrieves execution step traces for audit.
     */
    @Transactional(readOnly = true)
    public List<StepResponse> getSteps(String runId) {
        requireOwnedRun(runId);
        return stepRepository.findByRunIdOrderBySeqAsc(runId).stream()
                .map(this::mapToStepResponse)
                .collect(Collectors.toList());
    }

    /**
     * Retrieves discovered sources.
     */
    @Transactional(readOnly = true)
    public List<SourceEntity> getSources(String runId) {
        requireOwnedRun(runId);
        return sourceRepository.findByRunIdOrderBySourceNumberAsc(runId);
    }

    /**
     * Retrieves candidate claims and saved evidence for an owned run.
     */
    @Transactional(readOnly = true)
    public List<ClaimEntity> getClaims(String runId) {
        requireOwnedRun(runId);
        return claimRepository.findByRunId(runId);
    }

    @Transactional(readOnly = true)
    public void assertOwnership(String runId) {
        requireOwnedRun(runId);
    }

    private RunEntity requireOwnedRun(String runId) {
        return runRepository.findByIdAndUserId(runId, CurrentUser.requireId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Run not found"));
    }

    // -------------------------------------------------------------------------
    // Mappers
    // -------------------------------------------------------------------------

    private RunResponse mapToRunResponse(RunEntity entity) {
        RunResponse resp = new RunResponse();
        resp.setId(entity.getId());
        resp.setUserId(entity.getUserId());
        resp.setQuery(entity.getQuery());
        resp.setDepth(entity.getDepth());
        resp.setStatus(entity.getStatus());
        resp.setBudgetCapPaise(entity.getBudgetCapPaise());
        resp.setCostPaise(entity.getCostPaise());
        resp.setTokensIn(entity.getTokensIn());
        resp.setTokensOut(entity.getTokensOut());
        resp.setStartedAt(entity.getStartedAt());
        resp.setFinishedAt(entity.getFinishedAt());
        resp.setFailureReason(entity.getFailureReason());
        return resp;
    }

    private ReportResponse mapToReportResponse(ReportEntity entity) {
        ReportResponse resp = new ReportResponse();
        resp.setId(entity.getId());
        resp.setRunId(entity.getRunId());
        resp.setQuery(entity.getQuery());
        resp.setTitle(entity.getTitle());
        resp.setMarkdownContent(entity.getMarkdownContent());
        resp.setEvidencePolicy(entity.getEvidencePolicy());
        resp.setEvidenceManifestJson(entity.getEvidenceManifestJson());
        resp.setReportDraftJson(entity.getReportDraftJson());
        resp.setRevisionState(entity.getRevisionState() != null ? entity.getRevisionState() : "FINAL");
        resp.setPdfPath(entity.getPdfPath());
        resp.setVersion(entity.getVersion());
        resp.setConfidenceScore(entity.getConfidenceScore());
        resp.setTotalSources(entity.getTotalSources());
        resp.setVerifiedClaimsCount(entity.getVerifiedClaimsCount());
        resp.setUnverifiedClaimsCount(entity.getUnverifiedClaimsCount());
        resp.setCreatedAt(entity.getCreatedAt());
        return resp;
    }

    private StepResponse mapToStepResponse(StepEntity entity) {
        StepResponse resp = new StepResponse();
        resp.setId(entity.getId());
        resp.setRunId(entity.getRunId());
        resp.setSeq(entity.getSeq());
        resp.setAgent(entity.getAgent());
        resp.setAction(entity.getAction());
        resp.setPrompt(entity.getPrompt());
        resp.setResponse(entity.getResponse());
        resp.setTokensIn(entity.getTokensIn());
        resp.setTokensOut(entity.getTokensOut());
        resp.setCostPaise(entity.getCostPaise());
        resp.setDurationMs(entity.getDurationMs());
        resp.setCreatedAt(entity.getCreatedAt());
        return resp;
    }
}
