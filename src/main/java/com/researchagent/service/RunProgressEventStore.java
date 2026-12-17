package com.researchagent.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.researchagent.entity.RunProgressEventEntity;
import com.researchagent.repository.RunProgressEventRepository;
import com.researchagent.repository.RunRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class RunProgressEventStore {
    private final RunRepository runs;
    private final RunProgressEventRepository events;
    private final ObjectMapper mapper;

    public RunProgressEventStore(RunRepository runs, RunProgressEventRepository events, ObjectMapper mapper) {
        this.runs = runs; this.events = events; this.mapper = mapper;
    }

    /** A run-row lock serializes sequence allocation and commit order across workers. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public String append(String runId, Map<String, Object> fields) {
        var run = runs.findByIdForUpdate(runId).orElseThrow(() -> new IllegalArgumentException("Unknown run"));
        long sequence = run.getLastEventSequence() + 1;
        run.setLastEventSequence(sequence);
        Map<String, Object> payload = new LinkedHashMap<>(fields);
        payload.put("sequence", sequence);
        payload.put("runId", runId);
        try {
            String json = mapper.writeValueAsString(payload);
            events.saveAndFlush(new RunProgressEventEntity(runId, sequence, json, Instant.now()));
            return json;
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Cannot serialize progress event", ex);
        }
    }

    @Transactional(readOnly = true)
    public Replay replay(String runId, String userId, long after, int limit) {
        var run = runs.findByIdAndUserId(runId, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Run not found"));
        if (after < 0 || after > run.getLastEventSequence())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid event cursor");
        long first = events.findFirstByRunIdOrderBySequenceAsc(runId)
                .map(RunProgressEventEntity::getSequence).orElse(run.getLastEventSequence() + 1);
        List<RunProgressEventEntity> page = events.findByRunIdAndSequenceGreaterThanOrderBySequenceAsc(
                runId, after, PageRequest.of(0, Math.min(200, Math.max(1, limit))));
        boolean gap = after < first - 1 || (page.isEmpty() && after < run.getLastEventSequence());
        long previous = after;
        for (RunProgressEventEntity event : page) {
            if (event.getSequence() > previous + 1) gap = true;
            previous = event.getSequence();
        }
        return new Replay(page, gap, run.getLastEventSequence());
    }

    public record Replay(List<RunProgressEventEntity> events, boolean gap, long latestSequence) {}

    @Scheduled(cron = "0 0 3 * * *")
    @Transactional
    public void deleteExpiredTerminalEvents() {
        events.deleteExpiredTerminalEvents(Instant.now().minus(7, ChronoUnit.DAYS));
    }
}
