package com.researchagent.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.researchagent.entity.RunEntity;
import com.researchagent.repository.RunProgressEventRepository;
import com.researchagent.repository.RunRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.Instant;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@Import({RunProgressEventStore.class, RunProgressEventStoreTest.Config.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class RunProgressEventStoreTest {
    @TestConfiguration
    static class Config {
        @Bean ObjectMapper mapper() { return new ObjectMapper(); }
    }

    @Autowired RunRepository runs;
    @Autowired RunProgressEventRepository events;
    @Autowired RunProgressEventStore store;

    @Test
    void replayIsOrderedOwnedAndReportsRetentionGaps() {
        RunEntity run = new RunEntity();
        run.setId("run-1"); run.setUserId("alice"); run.setQuery("Question");
        run.setDepth("QUICK"); run.setStatus("RUNNING"); run.setStartedAt(Instant.now());
        runs.saveAndFlush(run);

        String first = store.append("run-1", Map.of("status", "PLANNING", "message", "one"));
        String second = store.append("run-1", Map.of("status", "SEARCHING", "message", "two"));
        assertThat(first).contains("\"sequence\":1");
        assertThat(second).contains("\"sequence\":2");
        assertThat(store.replay("run-1", "alice", 0, 100).events())
                .extracting(event -> event.getSequence()).containsExactly(1L, 2L);
        assertThat(store.replay("run-1", "alice", 1, 100).events())
                .extracting(event -> event.getSequence()).containsExactly(2L);
        assertThat(store.replay("run-1", "alice", 2, 100).events()).isEmpty();
        assertThatThrownBy(() -> store.replay("run-1", "bob", 0, 100))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> store.replay("run-1", "alice", 3, 100))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        events.deleteById(new com.researchagent.entity.RunProgressEventEntity.Key("run-1", 1));
        assertThat(store.replay("run-1", "alice", 0, 100).gap()).isTrue();
        assertThat(store.replay("run-1", "alice", 1, 100).gap()).isFalse();
        assertThat(store.replay("run-1", "alice", 0, 100).events())
                .extracting(event -> event.getSequence()).containsExactly(2L);
    }

    @Test
    void detectsInternalAndMissingTailSequences() {
        saveRun("holes", "RUNNING");
        for (int index = 0; index < 3; index++)
            store.append("holes", Map.of("status", "READING", "message", "step " + index));
        events.deleteById(new com.researchagent.entity.RunProgressEventEntity.Key("holes", 2));
        assertThat(store.replay("holes", "alice", 0, 100).gap()).isTrue();
        assertThat(store.replay("holes", "alice", 0, 100).events())
                .extracting(event -> event.getSequence()).containsExactly(1L, 3L);
        events.deleteById(new com.researchagent.entity.RunProgressEventEntity.Key("holes", 3));
        assertThat(store.replay("holes", "alice", 1, 100).gap()).isTrue();
    }

    @Test
    void cleanupRemovesOnlyOldTerminalHistory() {
        saveRun("done", "COMPLETED");
        saveRun("active", "RUNNING");
        Instant old = Instant.now().minusSeconds(8 * 24 * 60 * 60);
        events.save(new com.researchagent.entity.RunProgressEventEntity("done", 1, "{}", old));
        events.save(new com.researchagent.entity.RunProgressEventEntity("active", 1, "{}", old));
        events.flush();
        store.deleteExpiredTerminalEvents();
        assertThat(events.existsById(new com.researchagent.entity.RunProgressEventEntity.Key("done", 1))).isFalse();
        assertThat(events.existsById(new com.researchagent.entity.RunProgressEventEntity.Key("active", 1))).isTrue();
    }

    private void saveRun(String id, String status) {
        RunEntity run = new RunEntity();
        run.setId(id); run.setUserId("alice"); run.setQuery("Question");
        run.setDepth("QUICK"); run.setStatus(status); run.setStartedAt(Instant.now());
        runs.saveAndFlush(run);
    }
}
