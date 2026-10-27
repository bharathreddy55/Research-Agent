package com.researchagent.producer;

import com.researchagent.entity.ResearchJobOutboxEntity;
import com.researchagent.repository.ResearchJobOutboxRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
public class ResearchJobProducer {
    private static final Logger log = LoggerFactory.getLogger(ResearchJobProducer.class);

    private final ResearchJobOutboxRepository outboxRepository;

    public ResearchJobProducer(ResearchJobOutboxRepository outboxRepository) {
        this.outboxRepository = outboxRepository;
    }

    /** Called inside the same transaction that creates the run. No broker I/O occurs here. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueueJob(String runId, String userId, String query, String depth, long budgetCapPaise) {
        ResearchJobOutboxEntity event = new ResearchJobOutboxEntity();
        event.setRunId(runId);
        event.setUserId(userId);
        event.setQuery(query);
        event.setDepth(depth);
        event.setBudgetCapPaise(budgetCapPaise);
        event.setStatus("PENDING");
        event.setCreatedAt(Instant.now());
        event.setNextAttemptAt(event.getCreatedAt());
        outboxRepository.save(event);
        log.info("Recorded durable research job intent for run {}", runId);
    }
}
