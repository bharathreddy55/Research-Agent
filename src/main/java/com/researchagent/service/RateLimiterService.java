package com.researchagent.service;

import com.researchagent.repository.RunRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Set;

/**
 * Rate limiter & concurrency guardrail (PRD F10 & Audit B7).
 *
 * <p>Checks the configured maximum concurrent active runs per user (default: 3).
 * Counts only the authenticated user's active database rows and fails closed if
 * that query is unavailable.</p>
 */
@Service
public class RateLimiterService {

    private static final Logger log = LoggerFactory.getLogger(RateLimiterService.class);

    private static final Set<String> ACTIVE_STATUSES = Set.of(
            "PENDING", "QUEUED", "RUNNING", "PLANNING", "SEARCHING",
            "READING", "VERIFYING", "WRITING", "REFLECTING", "VALIDATING_CITATIONS"
    );

    private final RunRepository runRepository;

    @Value("${research-agent.limits.max-concurrent-runs-per-user:3}")
    private int maxConcurrentRunsPerUser;

    public RateLimiterService(RunRepository runRepository) {
        this.runRepository = runRepository;
    }

    /**
     * Checks if a user is allowed to start a new run.
     *
     * @param userId the authenticated user ID
     * @return true if allowed, false if concurrency limit reached
     */
    public boolean allowRun(String userId) {
        if (userId == null || userId.isBlank())
            throw new IllegalArgumentException("Authenticated user ID required");
        long activeCount = countActiveRuns(userId);
        if (activeCount >= maxConcurrentRunsPerUser) {
            log.warn("Rate limit exceeded for user {}: {} active runs (limit is {})",
                    userId, activeCount, maxConcurrentRunsPerUser);
            return false;
        }
        return true;
    }

    private long countActiveRuns(String userId) {
        try {
            return runRepository.countByUserIdAndStatusIn(userId, ACTIVE_STATUSES);
        } catch (Exception e) {
            log.error("Could not check active runs for user {} error_type={}", userId, e.getClass().getName());
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE, "Run admission temporarily unavailable");
        }
    }
}
