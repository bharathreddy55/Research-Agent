package com.researchagent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.researchagent.security.SessionStreams;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.PatternTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** Redis is a wake-up signal; replay and delivery use committed database events. */
@Service
public class RedisSseBridgeService implements MessageListener {
    private static final Logger log = LoggerFactory.getLogger(RedisSseBridgeService.class);
    private static final Long SSE_TIMEOUT_MS = 30 * 60 * 1000L;
    private static final int PAGE_SIZE = 200;

    private static final class Client {
        final SseEmitter emitter;
        final String userId;
        long cursor;
        boolean closed;
        Client(SseEmitter emitter, String userId, long cursor) {
            this.emitter = emitter; this.userId = userId; this.cursor = cursor;
        }
    }

    private final Map<String, List<Client>> activeEmitters = new ConcurrentHashMap<>();
    private final ObjectMapper objectMapper;
    private final RedisConnectionFactory connectionFactory;
    private final RunProgressEventStore store;
    @Value("${research-agent.sse.enabled:true}")
    private boolean enabled = true;

    public RedisSseBridgeService(ObjectMapper objectMapper, RedisConnectionFactory connectionFactory) {
        this(objectMapper, connectionFactory, null);
    }

    @Autowired
    public RedisSseBridgeService(ObjectMapper objectMapper, RedisConnectionFactory connectionFactory,
                                 RunProgressEventStore store) {
        this.objectMapper = objectMapper;
        this.connectionFactory = connectionFactory;
        this.store = store;
    }

    @PostConstruct
    public void init() {
        if (!enabled) return;
        try {
            if (connectionFactory != null) {
                RedisMessageListenerContainer container = new RedisMessageListenerContainer();
                container.setConnectionFactory(connectionFactory);
                container.addMessageListener(this, new PatternTopic("run:*:events"));
                container.afterPropertiesSet();
                container.start();
            }
        } catch (Exception e) {
            log.warn("Could not register Redis event wake-up listener (error type: {})", e.getClass().getSimpleName());
        }
    }

    /** Compatibility entry points for isolated tests; production supplies an owner and cursor. */
    public SseEmitter registerClient(String runId) { return registerClient(runId, null); }
    public SseEmitter registerClient(String runId, HttpSession session) {
        return registerClient(runId, session, null, 0);
    }

    public SseEmitter registerClient(String runId, HttpSession session, String userId, long after) {
        if (store != null) store.replay(runId, userId, after, 1); // validate ownership and cursor before opening
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        Client client = new Client(emitter, userId, after);
        Runnable detachSession = session == null ? () -> {} : SessionStreams.attach(session, emitter);
        activeEmitters.computeIfAbsent(runId, key -> new CopyOnWriteArrayList<>()).add(client);
        Runnable cleanup = () -> { removeClient(runId, client); detachSession.run(); };
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(error -> cleanup.run());
        try {
            emitter.send(SseEmitter.event().name("CONNECTED").data("{\"message\":\"Connected to progress stream\"}"));
            if (store != null) {
                drain(runId, client);
                if (!client.closed) emitter.send(SseEmitter.event().name("REPLAYED")
                        .data("{\"message\":\"Saved progress caught up\"}"));
            }
        } catch (Exception error) {
            cleanup.run();
            emitter.completeWithError(error);
        }
        return emitter;
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        forwardPayload(new String(message.getBody(), StandardCharsets.UTF_8));
    }

    public void forwardPayload(String payloadJson) {
        try {
            JsonNode node = objectMapper.readTree(payloadJson);
            String runId = node.path("runId").asText(null);
            if (runId == null) return;
            for (Client client : activeEmitters.getOrDefault(runId, List.of())) {
                if (store != null) drain(runId, client);
                else sendLegacy(runId, client, payloadJson, node.path("status").asText("EVENT"));
            }
        } catch (Exception error) {
            log.warn("Could not forward event wake-up (error type: {})", error.getClass().getSimpleName());
        }
    }

    private void drain(String runId, Client client) {
        synchronized (client) {
            if (client.closed) return;
            try {
                for (;;) {
                    var replay = store.replay(runId, client.userId, client.cursor, PAGE_SIZE);
                    if (replay.gap()) {
                        client.emitter.send(SseEmitter.event().name("GAP").data("{\"message\":\"Some saved progress events are unavailable\"}"));
                        // Resume at the first retained event. A fully expired history advances to latest.
                        if (replay.events().isEmpty()) client.cursor = replay.latestSequence();
                        else client.cursor = replay.events().getFirst().getSequence() - 1;
                    }
                    for (var event : replay.events()) {
                        if (event.getSequence() <= client.cursor) continue;
                        JsonNode payload = objectMapper.readTree(event.getPayloadJson());
                        String status = payload.path("status").asText("EVENT");
                        client.emitter.send(SseEmitter.event().id(Long.toString(event.getSequence()))
                                .name(status).data(event.getPayloadJson()));
                        client.cursor = event.getSequence();
                        if (isTerminal(status)) {
                            client.closed = true;
                            client.emitter.complete();
                            removeClient(runId, client);
                            return;
                        }
                    }
                    if (replay.events().size() < PAGE_SIZE) return;
                }
            } catch (Exception error) {
                log.debug("Closing progress stream for run {} (error type: {})", runId, error.getClass().getSimpleName());
                client.closed = true;
                removeClient(runId, client);
                client.emitter.completeWithError(error);
            }
        }
    }

    private void sendLegacy(String runId, Client client, String payload, String status) {
        synchronized (client) {
            if (client.closed) return;
            try {
                client.emitter.send(SseEmitter.event().name(status).data(payload));
                if (isTerminal(status)) {
                    client.closed = true;
                    client.emitter.complete();
                    removeClient(runId, client);
                }
            } catch (IOException error) {
                client.closed = true;
                removeClient(runId, client);
                client.emitter.completeWithError(error);
            }
        }
    }

    private static boolean isTerminal(String status) {
        return "COMPLETED".equalsIgnoreCase(status) || "FAILED".equalsIgnoreCase(status)
                || "CANCELLED".equalsIgnoreCase(status);
    }

    @Scheduled(fixedRate = 5000)
    public void sendHeartbeats() {
        activeEmitters.forEach((runId, clients) -> {
            for (Client client : clients) {
                if (store != null) drain(runId, client); // catches missed Redis wake-ups
                synchronized (client) {
                    if (client.closed) continue;
                    try { client.emitter.send(SseEmitter.event().comment("ping")); }
                    catch (Exception error) { removeClient(runId, client); client.closed = true; }
                }
            }
        });
    }

    private void removeClient(String runId, Client client) {
        List<Client> clients = activeEmitters.get(runId);
        if (clients != null) {
            clients.remove(client);
            if (clients.isEmpty()) activeEmitters.remove(runId, clients);
        }
    }

    public int getActiveClientCount(String runId) {
        return activeEmitters.getOrDefault(runId, List.of()).size();
    }
}
