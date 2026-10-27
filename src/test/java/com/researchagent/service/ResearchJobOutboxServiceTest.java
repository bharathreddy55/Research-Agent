package com.researchagent.service;

import com.researchagent.entity.ResearchJobOutboxEntity;
import com.researchagent.entity.RunEntity;
import com.researchagent.producer.ResearchJobProducer;
import com.researchagent.repository.ResearchJobOutboxRepository;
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
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@Import({ResearchJobProducer.class, ResearchJobOutboxService.class, RunPersistenceService.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ResearchJobOutboxServiceTest {
    @Autowired RunRepository runs;
    @Autowired ResearchJobOutboxRepository outbox;
    @Autowired ResearchJobProducer producer;
    @Autowired ResearchJobOutboxService delivery;
    @Autowired RunPersistenceService persistence;
    @Autowired PlatformTransactionManager transactionManager;

    private TransactionTemplate transactions() { return new TransactionTemplate(transactionManager); }

    @Test void rollbackLeavesNeitherRunNorPublicationIntent() {
        String id = UUID.randomUUID().toString();
        assertThatThrownBy(() -> transactions().executeWithoutResult(ignored -> {
            runs.saveAndFlush(run(id));
            producer.enqueueJob(id, "user", "question", "QUICK", 1500);
            outbox.flush();
            throw new IllegalStateException("abort");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(runs.findById(id)).isEmpty();
        assertThat(outbox.findById(id)).isEmpty();
        assertThat(delivery.claimNext()).isEmpty();
    }

    @Test void anotherTransactionCannotClaimBeforeCommit() throws Exception {
        String id = UUID.randomUUID().toString();
        try (var pool = Executors.newSingleThreadExecutor()) {
            transactions().executeWithoutResult(ignored -> {
                runs.saveAndFlush(run(id));
                producer.enqueueJob(id, "user", "question", "QUICK", 1500);
                outbox.flush();
                try {
                    assertThat(pool.submit(() -> delivery.claimNext()).get(5, TimeUnit.SECONDS)).isEmpty();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
        }
        assertThat(delivery.claimNext()).isPresent().get().extracting(ResearchJobOutboxService.Claim::runId)
                .isEqualTo(id);
    }

    @Test void expiredClaimRecoversAndStalePublisherCannotMarkItSent() {
        String id = UUID.randomUUID().toString();
        transactions().executeWithoutResult(ignored -> {
            runs.save(run(id));
            producer.enqueueJob(id, "user", "question", "QUICK", 1500);
        });
        ResearchJobOutboxService.Claim first = delivery.claimNext().orElseThrow();
        transactions().executeWithoutResult(ignored -> {
            ResearchJobOutboxEntity row = outbox.findById(id).orElseThrow();
            row.setLeaseExpiresAt(Instant.now().minusSeconds(1));
            outbox.save(row);
        });

        ResearchJobOutboxService.Claim recovered = delivery.claimNext().orElseThrow();
        assertThat(recovered.token()).isNotEqualTo(first.token());
        delivery.markDelivered(first);
        assertThat(outbox.findById(id).orElseThrow().getStatus()).isEqualTo("CLAIMED");
        delivery.markDelivered(recovered);
        assertThat(outbox.findById(id).orElseThrow().getStatus()).isEqualTo("SENT");
        assertThat(delivery.claimNext()).isEmpty();
    }

    @Test void failedPublicationStaysPendingWithBackoff() {
        String id = UUID.randomUUID().toString();
        transactions().executeWithoutResult(ignored -> {
            runs.save(run(id));
            producer.enqueueJob(id, "user", "question", "QUICK", 1500);
        });
        ResearchJobOutboxService.Claim claim = delivery.claimNext().orElseThrow();
        delivery.scheduleRetry(claim, "broker offline");

        ResearchJobOutboxEntity row = outbox.findById(id).orElseThrow();
        assertThat(row.getStatus()).isEqualTo("PENDING");
        assertThat(row.getLastError()).isEqualTo("broker offline");
        assertThat(row.getNextAttemptAt()).isAfter(Instant.now());
        assertThat(delivery.claimNext()).isEmpty();
    }

    @Test void duplicateMessageCannotStartRunTwice() {
        String id = UUID.randomUUID().toString();
        transactions().executeWithoutResult(ignored -> runs.save(run(id)));

        assertThat(persistence.tryStartRun(id)).isTrue();
        assertThat(persistence.tryStartRun(id)).isFalse();
        assertThat(runs.findById(id).orElseThrow().getStatus()).isEqualTo("RUNNING");
    }

    private RunEntity run(String id) {
        RunEntity row = new RunEntity();
        row.setId(id);
        row.setUserId("user");
        row.setQuery("question");
        row.setDepth("QUICK");
        row.setStatus("PENDING");
        row.setStartedAt(Instant.now());
        return row;
    }
}
