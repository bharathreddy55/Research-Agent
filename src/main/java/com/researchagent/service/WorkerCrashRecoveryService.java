package com.researchagent.service;

import com.researchagent.repository.RunRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/** Recovers only runs whose owned worker lease has expired according to database time. */
@Service
public class WorkerCrashRecoveryService {
    private static final Logger log = LoggerFactory.getLogger(WorkerCrashRecoveryService.class);
    private static final String EXPIRED_REASON = "Worker lease expired before research completed";
    private final RunRepository runRepository;

    public WorkerCrashRecoveryService(RunRepository runRepository) {
        this.runRepository = runRepository;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Scheduled(fixedDelayString = "${research-agent.worker.recovery-poll-ms:15000}",
            initialDelayString = "${research-agent.worker.recovery-poll-ms:15000}")
    @Transactional
    public void recoverDanglingRunsOnStartup() {
        List<String> expiredIds = runRepository.findExpiredWorkerRunIds(PageRequest.of(0, 100));
        int recovered = 0;
        for (String id : expiredIds) {
            var snapshot = runRepository.findById(id);
            if (snapshot.isEmpty() || snapshot.get().getAttemptId() == null) continue;
            recovered += runRepository.failIfLeaseExpired(id, snapshot.get().getAttemptId(), EXPIRED_REASON, Instant.now());
        }
        if (recovered > 0) log.warn("Marked {} runs with expired worker leases as interrupted", recovered);
    }
}
