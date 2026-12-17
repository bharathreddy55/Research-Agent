package com.researchagent.event;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.researchagent.agent.RunEventListener;
import com.researchagent.model.AgentType;
import com.researchagent.model.RunStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import com.researchagent.service.RunProgressEventStore;

/**
 * Persists run lifecycle events, then signals SSE bridges through the
 * per-run Redis Pub/Sub channel {@code run:{runId}:events}.
 *
 * <p>Event JSON schema:
 * <pre>
 * {
 *   "runId":     "uuid",
 *   "status":    "PLANNING | SEARCHING | ... | COMPLETED | FAILED",
 *   "agent":     "PLANNER | SEARCHER | ... | SYSTEM",
 *   "message":   "human-readable status text",
 *   "tokensIn":  42,
 *   "tokensOut": 137,
 *   "costPaise": 12,
 *   "ts":        "2025-01-01T00:00:00Z"
 * }
 * </pre>
 * </p>
 */
@Component
public class RedisEventPublisher implements RunEventListener {

    private static final Logger log = LoggerFactory.getLogger(RedisEventPublisher.class);
    static final String CHANNEL_PREFIX = "run:";
    static final String CHANNEL_SUFFIX = ":events";

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final org.springframework.beans.factory.ObjectProvider<com.researchagent.service.RedisSseBridgeService> sseBridgeProvider;
    private final RunProgressEventStore eventStore;

    public RedisEventPublisher(StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
        this(redisTemplate, objectMapper, null, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public RedisEventPublisher(
            @org.springframework.beans.factory.annotation.Autowired(required = false) StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            org.springframework.beans.factory.ObjectProvider<com.researchagent.service.RedisSseBridgeService> sseBridgeProvider,
            RunProgressEventStore eventStore) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.sseBridgeProvider = sseBridgeProvider;
        this.eventStore = eventStore;
    }

    /**
     * Commits a JSON event before signaling the Redis channel for {@code runId}.
     * Status and agent enums are serialized as their {@code name()} strings.
     */
    @Override
    public void onEvent(String runId, RunStatus status, AgentType agent, String message,
                        int tokensIn, int tokensOut, long costPaise) {
        String channel = CHANNEL_PREFIX + runId + CHANNEL_SUFFIX;
        String agentName  = agent  != null ? agent.name()  : "SYSTEM";
        String statusName = status != null ? status.name() : "UNKNOWN";
        Map<String, Object> fields = buildFields(runId, statusName, agentName, message, tokensIn, tokensOut, costPaise);
        String payload = eventStore == null ? buildPayload(fields) : eventStore.append(runId, fields);
        if (payload == null) return;
        try {
            if (redisTemplate != null) {
                redisTemplate.convertAndSend(channel, payload);
                log.debug("Published event for run {} agent {}", runId, agentName);
            }
        } catch (Exception e) {
            // The event is already durable; the bridge also polls for missed signals.
            log.warn("Failed to publish Redis event for run {} agent {} (error type: {})", runId, agentName, e.getClass().getSimpleName());
        }

        try {
            com.researchagent.service.RedisSseBridgeService sseBridge = sseBridgeProvider == null ? null : sseBridgeProvider.getIfAvailable();
            if (sseBridge != null) {
                sseBridge.forwardPayload(payload);
            }
        } catch (Exception ignored) {}
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private Map<String, Object> buildFields(String runId, String status, String agent, String message,
                                int tokensIn, int tokensOut, long costPaise) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("runId",     runId);
        payload.put("status",    status);
        payload.put("agent",     agent);
        payload.put("message",   message);
        payload.put("tokensIn",  tokensIn);
        payload.put("tokensOut", tokensOut);
        payload.put("costPaise", costPaise);
        payload.put("ts",        Instant.now().toString());
        return payload;
    }

    private String buildPayload(Map<String, Object> payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            log.error("Cannot serialize Redis event (error type: {})", e.getClass().getSimpleName());
            return null;
        }
    }
}
