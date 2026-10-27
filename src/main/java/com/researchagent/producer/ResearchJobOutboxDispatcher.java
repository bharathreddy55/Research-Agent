package com.researchagent.producer;

import com.researchagent.config.RabbitMQConfig;
import com.researchagent.service.ResearchJobOutboxService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.concurrent.TimeUnit;

/** Publishes committed outbox rows. Confirmation and routing are required before marking SENT. */
@Component
public class ResearchJobOutboxDispatcher {
    private static final Logger log = LoggerFactory.getLogger(ResearchJobOutboxDispatcher.class);
    private final ResearchJobOutboxService outboxService;
    private final RabbitTemplate rabbitTemplate;

    public ResearchJobOutboxDispatcher(ResearchJobOutboxService outboxService, RabbitTemplate rabbitTemplate) {
        this.outboxService = outboxService;
        this.rabbitTemplate = rabbitTemplate;
    }

    @Scheduled(fixedDelayString = "${research-agent.outbox.poll-ms:2000}", initialDelayString = "${research-agent.outbox.poll-ms:2000}")
    public void dispatchDue() {
        for (int i = 0; i < 20; i++) {
            Optional<ResearchJobOutboxService.Claim> next = outboxService.claimNext();
            if (next.isEmpty()) return;
            ResearchJobOutboxService.Claim claim = next.get();
            try {
                CorrelationData confirmation = new CorrelationData(claim.runId() + ":" + claim.token());
                rabbitTemplate.convertAndSend(RabbitMQConfig.RESEARCH_EXCHANGE, RabbitMQConfig.RESEARCH_ROUTING_KEY,
                        claim.message(), message -> {
                            message.getMessageProperties().setMessageId(claim.runId());
                            message.getMessageProperties().setDeliveryMode(MessageDeliveryMode.PERSISTENT);
                            return message;
                        }, confirmation);
                CorrelationData.Confirm result = confirmation.getFuture().get(15, TimeUnit.SECONDS);
                if (!result.isAck()) throw new IllegalStateException("Broker rejected publication");
                if (confirmation.getReturned() != null) throw new IllegalStateException("Message was unroutable");
                outboxService.markDelivered(claim);
                log.info("Published research job for run {}", claim.runId());
            } catch (Exception e) {
                if (e instanceof InterruptedException) Thread.currentThread().interrupt();
                log.warn("Publication of run {} failed: {}", claim.runId(), e.getClass().getSimpleName());
                outboxService.scheduleRetry(claim, "Publication failed: " + e.getClass().getSimpleName());
                if (Thread.currentThread().isInterrupted()) return;
            }
        }
    }
}
