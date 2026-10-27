package com.researchagent.service;

import com.researchagent.dto.ResearchJobMessage;
import com.researchagent.entity.ResearchJobOutboxEntity;
import com.researchagent.repository.ResearchJobOutboxRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Short database transactions around outbox claims and publication results. */
@Service
public class ResearchJobOutboxService {
    private static final int LEASE_SECONDS = 90;
    private final ResearchJobOutboxRepository repository;

    public ResearchJobOutboxService(ResearchJobOutboxRepository repository) {
        this.repository = repository;
    }

    public record Claim(String runId, String token, ResearchJobMessage message) {}

    @Transactional
    public Optional<Claim> claimNext() {
        Instant now = Instant.now();
        List<String> ids = repository.findDueIds(now, PageRequest.of(0, 32));
        for (String id : ids) {
            Optional<ResearchJobOutboxEntity> found = repository.findByIdForUpdate(id);
            if (found.isEmpty()) continue;
            ResearchJobOutboxEntity row = found.get();
            boolean pending = "PENDING".equals(row.getStatus()) && !row.getNextAttemptAt().isAfter(now);
            boolean expired = "CLAIMED".equals(row.getStatus())
                    && row.getLeaseExpiresAt() != null && !row.getLeaseExpiresAt().isAfter(now);
            if (!pending && !expired) continue;
            String token = UUID.randomUUID().toString();
            row.setStatus("CLAIMED");
            row.setClaimToken(token);
            row.setLeaseExpiresAt(now.plusSeconds(LEASE_SECONDS));
            row.setAttemptCount(row.getAttemptCount() + 1);
            repository.save(row);
            return Optional.of(new Claim(id, token, new ResearchJobMessage(id, row.getUserId(),
                    row.getQuery(), row.getDepth(), row.getBudgetCapPaise())));
        }
        return Optional.empty();
    }

    @Transactional
    public void markDelivered(Claim claim) {
        repository.findByIdForUpdate(claim.runId()).ifPresent(row -> {
            if (!ownsClaim(row, claim)) return;
            row.setStatus("SENT");
            row.setDeliveredAt(Instant.now());
            row.setLeaseExpiresAt(null);
            row.setClaimToken(null);
            row.setLastError(null);
            repository.save(row);
        });
    }

    @Transactional
    public void scheduleRetry(Claim claim, String reason) {
        repository.findByIdForUpdate(claim.runId()).ifPresent(row -> {
            if (!ownsClaim(row, claim)) return;
            int shift = Math.min(row.getAttemptCount(), 6);
            row.setStatus("PENDING");
            row.setNextAttemptAt(Instant.now().plusSeconds(1L << shift));
            row.setLeaseExpiresAt(null);
            row.setClaimToken(null);
            row.setLastError(reason == null ? "Unknown publication failure"
                    : reason.substring(0, Math.min(reason.length(), 256)));
            repository.save(row);
        });
    }

    private boolean ownsClaim(ResearchJobOutboxEntity row, Claim claim) {
        return "CLAIMED".equals(row.getStatus()) && claim.token().equals(row.getClaimToken());
    }
}
