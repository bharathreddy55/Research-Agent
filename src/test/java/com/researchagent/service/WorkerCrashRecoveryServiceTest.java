package com.researchagent.service;

import com.researchagent.entity.RunEntity;
import com.researchagent.execution.RunLeaseLostException;
import com.researchagent.model.Run;
import com.researchagent.model.RunStatus;
import com.researchagent.repository.RunRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@Import({WorkerCrashRecoveryService.class, RunPersistenceService.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class WorkerCrashRecoveryServiceTest {
    @Autowired RunRepository runs;
    @Autowired WorkerCrashRecoveryService recovery;
    @Autowired RunPersistenceService persistence;
    @Autowired PlatformTransactionManager transactionManager;

    private TransactionTemplate transactions() { return new TransactionTemplate(transactionManager); }

    @Test void startingAnotherInstanceLeavesHealthyWorkerRunning() {
        String id = UUID.randomUUID().toString();
        RunEntity row = run(id, "READING");
        row.setWorkerId("worker-a");
        row.setAttemptId("attempt-a");
        row.setLastHeartbeatAt(Instant.now());
        row.setLeaseExpiresAt(Instant.now().plusSeconds(120));
        runs.save(row);

        recovery.recoverDanglingRunsOnStartup();

        assertThat(runs.findById(id).orElseThrow().getStatus()).isEqualTo("READING");
        assertThat(runs.findById(id).orElseThrow().getAttemptId()).isEqualTo("attempt-a");
    }

    @Test void onlyExpiredWorkerLeaseFailsAndRecoveryIsIdempotent() {
        String expired = UUID.randomUUID().toString();
        RunEntity row = run(expired, "SEARCHING");
        row.setWorkerId("dead-worker");
        row.setAttemptId("dead-attempt");
        row.setLastHeartbeatAt(Instant.now().minusSeconds(120));
        row.setLeaseExpiresAt(Instant.now().minusSeconds(60));
        runs.save(row);
        String queued = UUID.randomUUID().toString();
        runs.save(run(queued, "PENDING"));
        String legacy = UUID.randomUUID().toString();
        runs.save(run(legacy, "RUNNING"));

        recovery.recoverDanglingRunsOnStartup();
        recovery.recoverDanglingRunsOnStartup();

        assertThat(runs.findById(expired).orElseThrow().getStatus()).isEqualTo("FAILED");
        assertThat(runs.findById(expired).orElseThrow().getFailureReason()).contains("lease expired");
        assertThatThrownBy(() -> persistence.failRun(expired, "dead-attempt", "late worker failure"))
                .isInstanceOf(RunLeaseLostException.class);
        assertThat(runs.findById(queued).orElseThrow().getStatus()).isEqualTo("PENDING");
        assertThat(runs.findById(legacy).orElseThrow().getStatus()).isEqualTo("RUNNING");
    }

    @Test void cancelledRunRemainsTerminalEvenWithExpiredLease() {
        String id = UUID.randomUUID().toString();
        RunEntity row = run(id, "CANCELLED");
        row.setAttemptId("old-attempt");
        row.setLeaseExpiresAt(Instant.now().minusSeconds(30));
        runs.save(row);

        recovery.recoverDanglingRunsOnStartup();

        assertThat(runs.findById(id).orElseThrow().getStatus()).isEqualTo("CANCELLED");
    }

    @Test void heartbeatExtendsOwnedLeaseAndStaleAttemptCannotWriteResult() {
        String id = UUID.randomUUID().toString();
        runs.save(run(id, "PENDING"));
        String token = persistence.claimRun(id, "worker-a").orElseThrow();
        Instant initialExpiry = runs.findById(id).orElseThrow().getLeaseExpiresAt();
        assertThat(persistence.heartbeat(id, token)).isTrue();
        assertThat(runs.findById(id).orElseThrow().getLeaseExpiresAt()).isAfterOrEqualTo(initialExpiry);
        assertThat(persistence.isLeaseActive(id, token)).isTrue();

        transactions().executeWithoutResult(ignored -> {
            RunEntity row = runs.findById(id).orElseThrow();
            row.setAttemptId("replacement-attempt");
            runs.save(row);
        });
        assertThat(persistence.heartbeat(id, token)).isFalse();
        assertThat(persistence.isLeaseActive(id, token)).isFalse();
        assertThatThrownBy(() -> persistence.persistRunResult(id, token,
                Run.builder().id(id).status(RunStatus.COMPLETED).build()))
                .isInstanceOf(RunLeaseLostException.class);
        assertThatThrownBy(() -> persistence.failRun(id, token, "stale failure"))
                .isInstanceOf(RunLeaseLostException.class);
        assertThat(runs.findById(id).orElseThrow().getStatus()).isEqualTo("RUNNING");
    }

    @Test void cancellationBeforeFinalWriteKeepsCancelledStatus() {
        String id = UUID.randomUUID().toString();
        runs.save(run(id, "PENDING"));
        String token = persistence.claimRun(id, "worker-a").orElseThrow();
        transactions().executeWithoutResult(ignored -> {
            RunEntity row = runs.findById(id).orElseThrow();
            row.setStatus("CANCELLED");
            row.setLeaseExpiresAt(Instant.now().minusSeconds(1));
            runs.save(row);
        });

        RunStatus result = persistence.persistRunResult(id, token,
                Run.builder().id(id).status(RunStatus.COMPLETED).costPaise(7).build());

        assertThat(result).isEqualTo(RunStatus.CANCELLED);
        assertThat(runs.findById(id).orElseThrow().getStatus()).isEqualTo("CANCELLED");
        assertThat(runs.findById(id).orElseThrow().getCostPaise()).isEqualTo(7);
    }

    private RunEntity run(String id, String status) {
        RunEntity row = new RunEntity();
        row.setId(id);
        row.setUserId("user");
        row.setQuery("question");
        row.setDepth("QUICK");
        row.setStatus(status);
        row.setStartedAt(Instant.now());
        return row;
    }
}
