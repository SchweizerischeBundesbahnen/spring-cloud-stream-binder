package com.solace.spring.cloud.stream.binder.inbound.topic;

import com.solace.spring.cloud.stream.binder.properties.SolaceConsumerProperties;
import com.solace.spring.cloud.stream.binder.provisioning.SolaceConsumerDestination;
import com.solace.spring.cloud.stream.binder.provisioning.SolaceEndpointProvisioner;
import com.solace.spring.cloud.stream.binder.util.QualityOfService;
import com.solacesystems.jcsmp.BytesMessage;
import com.solacesystems.jcsmp.JCSMPFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.cloud.stream.binder.ExtendedConsumerProperties;
import org.springframework.integration.channel.DirectChannel;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageHandler;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.awaitility.Awaitility.await;

/**
 * A topic consumer hands the messages held during a pause to its worker threads before newer ones, and its worker
 * threads end with the binding.
 * <p>
 * The tests need no broker. They hand each message to the consumer as the multiplexer does on the JCSMP dispatcher
 * thread.
 */
class JCSMPInboundTopicMessageProducerTest {
    private static final Duration AWAIT_TIMEOUT = Duration.ofSeconds(10);
    private static final JCSMPInboundTopicMessageMultiplexer.LivecycleHooks NO_SUBSCRIPTIONS =
            new JCSMPInboundTopicMessageMultiplexer.LivecycleHooks() {
                @Override
                public void start(JCSMPInboundTopicMessageProducer producer) {
                }

                @Override
                public void stop(JCSMPInboundTopicMessageProducer producer) {
                }
            };

    private final CountDownLatch handlerEntered = new CountDownLatch(1);
    private final CountDownLatch handlerRelease = new CountDownLatch(1);
    private final String bindingDestination = "topic/" + UUID.randomUUID();
    private JCSMPInboundTopicMessageProducer producer;

    @AfterEach
    void releaseTheHandlerAndDestroyTheConsumer() {
        handlerRelease.countDown();
        producer.destroy();
    }

    @Test
    void aMessage_heldDuringThePause_isHandledBeforeAMessageThatArrivesAfterTheResume() {
        List<String> handledPayloads = new CopyOnWriteArrayList<>();
        startConsumer(message -> {
            handledPayloads.add(new String((byte[]) message.getPayload(), StandardCharsets.UTF_8));
            holdTheWorker(message);
        });
        producer.onReceive(directMessage("first"));
        awaitHandlerEntered();
        producer.pause();
        producer.onReceive(directMessage("held during the pause"));

        producer.resume();
        producer.onReceive(directMessage("after the resume"));
        handlerRelease.countDown();

        await().atMost(AWAIT_TIMEOUT)
                .untilAsserted(() -> assertThat(handledPayloads)
                        .containsExactly("first", "held during the pause", "after the resume"));
    }

    @Test
    void aDestroyedConsumer_endsItsWorkerThreads() {
        AtomicReference<Thread> worker = new AtomicReference<>();
        startConsumer(message -> worker.set(Thread.currentThread()));
        producer.onReceive(directMessage());
        await().atMost(AWAIT_TIMEOUT).until(() -> worker.get() != null);

        producer.destroy();

        await().atMost(AWAIT_TIMEOUT).until(() -> !worker.get().isAlive());
    }

    @Test
    void aHandOver_toADestroyedConsumer_throwsNoException() {
        startConsumer(message -> {
        });
        producer.destroy();

        assertThatCode(() -> producer.onReceive(directMessage()))
                .as("the multiplexer may hand over a message while the binding is being unbound")
                .doesNotThrowAnyException();
    }

    private void startConsumer(MessageHandler handler) {
        ExtendedConsumerProperties<SolaceConsumerProperties> consumerProperties =
                new ExtendedConsumerProperties<>(new SolaceConsumerProperties());
        consumerProperties.getExtension().setQualityOfService(QualityOfService.AT_MOST_ONCE);
        consumerProperties.setConcurrency(1);
        // A consumer of direct messages provisions nothing on the broker, so it needs no session.
        SolaceConsumerDestination consumerDestination = (SolaceConsumerDestination) new SolaceEndpointProvisioner(null, Optional.empty())
                .provisionConsumerDestination(bindingDestination, null, consumerProperties);

        DirectChannel outputChannel = new DirectChannel();
        outputChannel.subscribe(handler);

        producer = new JCSMPInboundTopicMessageProducer(consumerDestination, null, consumerProperties,
                new DefaultListableBeanFactory(), Optional.empty(), Optional.empty(), NO_SUBSCRIPTIONS);
        producer.setOutputChannel(outputChannel);
        producer.afterPropertiesSet();
        producer.start();
    }

    private void holdTheWorker(Message<?> message) {
        handlerEntered.countDown();
        try {
            assertThat(handlerRelease.await(AWAIT_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS))
                    .as("the test released the handler in time")
                    .isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private void awaitHandlerEntered() {
        await().atMost(AWAIT_TIMEOUT).until(() -> handlerEntered.getCount() == 0);
    }

    private static BytesMessage directMessage() {
        return directMessage(UUID.randomUUID().toString());
    }

    private static BytesMessage directMessage(String payload) {
        BytesMessage message = JCSMPFactory.onlyInstance().createMessage(BytesMessage.class);
        message.setData(payload.getBytes(StandardCharsets.UTF_8));
        return message;
    }
}
