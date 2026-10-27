package com.researchagent.producer;

import com.researchagent.dto.ResearchJobMessage;
import com.researchagent.service.ResearchJobOutboxService;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class ResearchJobOutboxDispatcherTest {
    private final FakeOutbox outbox = new FakeOutbox();
    private final FakeBroker broker = new FakeBroker();
    private final ResearchJobOutboxDispatcher dispatcher = new ResearchJobOutboxDispatcher(outbox, broker);

    @Test void confirmedPersistentRoutedMessageMarksIntentDelivered() {
        outbox.queue(claim());
        dispatcher.dispatchDue();

        assertThat(outbox.delivered).isEqualTo(1);
        assertThat(outbox.retried).isZero();
        assertThat(broker.messageId).isEqualTo("run-1");
        assertThat(broker.deliveryMode).isEqualTo(MessageDeliveryMode.PERSISTENT);
    }

    @Test void brokerNackRetainsIntentForRetry() {
        outbox.queue(claim());
        broker.mode = "NACK";
        dispatcher.dispatchDue();

        assertThat(outbox.delivered).isZero();
        assertThat(outbox.retried).isEqualTo(1);
    }

    @Test void unroutableMessageRetainsIntentForRetry() {
        outbox.queue(claim());
        broker.mode = "RETURN";
        dispatcher.dispatchDue();

        assertThat(outbox.delivered).isZero();
        assertThat(outbox.retried).isEqualTo(1);
    }

    @Test void publicationExceptionRetainsIntentForRetry() {
        outbox.queue(claim());
        broker.mode = "THROW";
        dispatcher.dispatchDue();

        assertThat(outbox.delivered).isZero();
        assertThat(outbox.retried).isEqualTo(1);
    }

    private ResearchJobOutboxService.Claim claim() {
        return new ResearchJobOutboxService.Claim("run-1", "token-1",
                new ResearchJobMessage("run-1", "user", "question", "QUICK", 1500));
    }

    private static final class FakeOutbox extends ResearchJobOutboxService {
        private final Deque<Claim> claims = new ArrayDeque<>();
        private int delivered;
        private int retried;
        private FakeOutbox() { super(null); }
        private void queue(Claim claim) { claims.add(claim); }
        @Override public Optional<Claim> claimNext() { return Optional.ofNullable(claims.poll()); }
        @Override public void markDelivered(Claim claim) { delivered++; }
        @Override public void scheduleRetry(Claim claim, String reason) { retried++; }
    }

    private static final class FakeBroker extends RabbitTemplate {
        private String mode = "ACK";
        private String messageId;
        private MessageDeliveryMode deliveryMode;

        @Override public void convertAndSend(String exchange, String routingKey, Object object,
                                              MessagePostProcessor processor, CorrelationData correlationData) {
            if ("THROW".equals(mode)) throw new IllegalStateException("broker offline");
            Message sent = processor.postProcessMessage(new Message(new byte[0], new MessageProperties()));
            messageId = sent.getMessageProperties().getMessageId();
            deliveryMode = sent.getMessageProperties().getDeliveryMode();
            if ("RETURN".equals(mode)) {
                correlationData.setReturned(new ReturnedMessage(sent, 312, "NO_ROUTE", exchange, routingKey));
            }
            correlationData.getFuture().complete(new CorrelationData.Confirm(!"NACK".equals(mode), null));
        }
    }
}
