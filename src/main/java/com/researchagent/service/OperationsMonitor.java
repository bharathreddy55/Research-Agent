package com.researchagent.service;

import com.researchagent.repository.ResearchJobOutboxRepository;
import com.researchagent.repository.RunRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

/** Emits bounded, machine-readable warning signals for an external log alert rule. */
@Component
public class OperationsMonitor {
    private static final Logger log = LoggerFactory.getLogger(OperationsMonitor.class);
    private final RunRepository runs;
    private final ResearchJobOutboxRepository outbox;

    public OperationsMonitor(RunRepository runs, ResearchJobOutboxRepository outbox) {
        this.runs = runs;
        this.outbox = outbox;
    }

    @Scheduled(fixedDelayString = "${research-agent.operations.monitor-ms:60000}")
    public void inspect() {
        Instant now = Instant.now();
        try {
            long overdue = outbox.countByStatusInAndCreatedAtBefore(
                    List.of("PENDING", "CLAIMED"), now.minus(10, ChronoUnit.MINUTES));
            long failed = runs.countByStatusAndFinishedAtAfter("FAILED", now.minus(15, ChronoUnit.MINUTES));
            if (overdue > 0) log.warn("operations_signal=outbox_overdue count={}", overdue);
            if (failed > 0) log.warn("operations_signal=recent_failed_runs count={}", failed);
        } catch (Exception ex) {
            log.error("operations_signal=monitor_query_failed error_type={}", ex.getClass().getSimpleName());
        }
    }
}
