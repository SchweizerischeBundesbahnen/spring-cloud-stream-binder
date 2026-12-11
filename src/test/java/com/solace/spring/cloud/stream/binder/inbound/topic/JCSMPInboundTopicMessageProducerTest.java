package com.solace.spring.cloud.stream.binder.inbound.topic;

import com.solace.spring.cloud.stream.binder.meter.SolaceMessageMeterBinder;
import com.solace.spring.cloud.stream.binder.meter.SolaceMeterAccessor;
import com.solace.spring.cloud.stream.binder.properties.SolaceConsumerProperties;
import com.solace.spring.cloud.stream.binder.provisioning.SolaceConsumerDestination;
import com.solace.spring.cloud.stream.binder.provisioning.SolaceEndpointProvisioner;
import com.solace.spring.cloud.stream.binder.util.QualityOfService;
import com.solacesystems.jcsmp.BytesMessage;
import com.solacesystems.jcsmp.JCSMPFactory;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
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
 * A topic consumer records the same backlog meters as a queue consumer, and names its worker threads the same way, so
 * that one dashboard and one thread dump work for both kinds of consumer. It hands the messages held during a pause to
 * its worker threads before newer ones, and its worker threads end with the binding.
 * <p>
 * The tests need no broker. They hand each message to the consumer as the multiplexer does on the JCSMP dispatcher
 * thread. Every test has its own binding destination, because the tests of this class run in parallel and some of
 * them look for threads by name.
 * <p>
 * A test that counts waiting messages sends one message and waits until the only worker holds it. Only then does it
 * send the rest. A sample taken earlier would count the first message as waiting, and the maximum of the meter would
 * keep that count.
 */
class JCSMPInboundTopicMessageProducerTest {
    private static final String BINDING_NAME = "topic-consumer";
    private static final Duration AWAIT_TIMEOUT = Duration.ofSeconds(10);
    private static final long ONE_BACKLOG_SAMPLE_INTERVAL_MS = 1000;
    private static final JCSMPInboundTopicMessageMultiplexer.LivecycleHooks NO_SUBSCRIPTIONS =
            new JCSMPInboundTopicMessageMultiplexer.LivecycleHooks() {
                @Override
                public void start(JCSMPInboundTopicMessageProducer producer) {
                }

                @Override
                public void stop(JCSMPInboundTopicMessageProducer producer) {
                }
            };

    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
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
    void aMessage_behindABusyWorker_isCountedInTheQueueSize() {
        startConsumer(this::holdTheWorker);

        producer.onReceive(directMessage());
        awaitHandlerEntered();
        producer.onReceive(directMessage());
        producer.onReceive(directMessage());

        await().atMost(AWAIT_TIMEOUT)
                .untilAsserted(() -> assertThat(bindingMeter(SolaceMessageMeterBinder.METER_NAME_QUEUE_SIZE).max())
                        .as("one message is in the handler, the other two wait for the only worker")
                        .isEqualTo(2));
    }

    @Test
    void aMessage_thatTheHandlerHolds_isCountedAsActive() {
        startConsumer(this::holdTheWorker);

        producer.onReceive(directMessage());

        await().atMost(AWAIT_TIMEOUT)
                .untilAsserted(() -> assertThat(bindingMeter(SolaceMessageMeterBinder.METER_NAME_ACTIVE_MESSAGES_SIZE).max())
                        .isEqualTo(1));
    }

    @Test
    void aMessage_behindABusyWorker_setsTheBackpressureToItsAge() {
        startConsumer(this::holdTheWorker);

        producer.onReceive(directMessage());
        producer.onReceive(directMessage());

        await().atMost(AWAIT_TIMEOUT)
                .untilAsserted(() -> assertThat(bindingMeter(SolaceMessageMeterBinder.METER_NAME_QUEUE_BACKPRESSURE).max())
                        .as("the sampler runs every second, so its second sample finds the waiting message older than"
                                + " one second (value in milliseconds)")
                        .isBetween((double) ONE_BACKLOG_SAMPLE_INTERVAL_MS, (double) AWAIT_TIMEOUT.toMillis()));
    }

    @Test
    void aMessage_behindABusyWorker_recordsTheTimeItWaited() {
        startConsumer(this::holdTheWorker);

        producer.onReceive(directMessage());
        awaitHandlerEntered();
        producer.onReceive(directMessage());
        long secondReceivedNanos = System.nanoTime();
        awaitOneWaitingMessageSampled();
        long heldMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - secondReceivedNanos);
        handlerRelease.countDown();

        await().atMost(AWAIT_TIMEOUT)
                .untilAsserted(() -> assertThat(bindingMeter(SolaceMessageMeterBinder.METER_NAME_QUEUE_WAIT_TIME).count())
                        .isEqualTo(2));
        assertThat(bindingMeter(SolaceMessageMeterBinder.METER_NAME_QUEUE_WAIT_TIME).max())
                .as("the second message waited at least as long as the first one held the only worker"
                        + " (value in milliseconds)")
                .isBetween((double) heldMs, (double) AWAIT_TIMEOUT.toMillis());
    }

    @Test
    void aMessage_whoseHandlerThrows_isStillCountedInTheProcessingTime() {
        startConsumer(message -> {
            throw new IllegalStateException("the handler of this test always fails");
        });

        producer.onReceive(directMessage());

        await().atMost(AWAIT_TIMEOUT)
                .untilAsserted(() -> assertThat(bindingMeter(SolaceMessageMeterBinder.METER_NAME_PROCESSING_TIME).count())
                        .isEqualTo(1));
    }

    @Test
    void aWorkerThread_isNamedAfterTheBindingDestination() {
        AtomicReference<String> handlerThreadName = new AtomicReference<>();
        startConsumer(message -> handlerThreadName.set(Thread.currentThread().getName()));

        producer.onReceive(directMessage());

        await().atMost(AWAIT_TIMEOUT)
                .untilAsserted(() -> assertThat(handlerThreadName.get()).isEqualTo(bindingDestination + "-0"));
    }

    @Test
    void aMessage_thatArrivesWhilePaused_isCountedInTheQueueSize() {
        startConsumer(message -> {
        });
        producer.pause();

        producer.onReceive(directMessage());
        producer.onReceive(directMessage());

        await().atMost(AWAIT_TIMEOUT)
                .untilAsserted(() -> assertThat(bindingMeter(SolaceMessageMeterBinder.METER_NAME_QUEUE_SIZE).max())
                        .isEqualTo(2));
    }

    @Test
    void aMessage_thatArrivesWhilePaused_setsTheBackpressureToItsAge() {
        startConsumer(message -> {
        });
        producer.pause();

        producer.onReceive(directMessage());

        await().atMost(AWAIT_TIMEOUT)
                .untilAsserted(() -> assertThat(bindingMeter(SolaceMessageMeterBinder.METER_NAME_QUEUE_BACKPRESSURE).max())
                        .isBetween((double) ONE_BACKLOG_SAMPLE_INTERVAL_MS, (double) AWAIT_TIMEOUT.toMillis()));
    }

    @Test
    void aMessage_thatArrivesWhilePaused_getsAWaitTimeThatIncludesThePause() {
        startConsumer(message -> {
        });
        producer.pause();

        producer.onReceive(directMessage());
        long receivedNanos = System.nanoTime();
        awaitOneWaitingMessageSampled();
        long pausedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - receivedNanos);
        producer.resume();

        await().atMost(AWAIT_TIMEOUT)
                .untilAsserted(() -> assertThat(bindingMeter(SolaceMessageMeterBinder.METER_NAME_QUEUE_WAIT_TIME).count())
                        .isEqualTo(1));
        assertThat(bindingMeter(SolaceMessageMeterBinder.METER_NAME_QUEUE_WAIT_TIME).max())
                .as("the wait time of a message held during a pause starts when it arrives, not at the resume"
                        + " (value in milliseconds)")
                .isBetween((double) pausedMs, (double) AWAIT_TIMEOUT.toMillis());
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
    void aMessage_behindABusyWorkerAfterAResume_setsTheBackpressureToItsAge() {
        startConsumer(this::holdTheWorker);
        producer.onReceive(directMessage());
        awaitHandlerEntered();
        producer.pause();
        producer.resume();

        producer.onReceive(directMessage());

        await().atMost(AWAIT_TIMEOUT)
                .untilAsserted(() -> assertThat(bindingMeter(SolaceMessageMeterBinder.METER_NAME_QUEUE_BACKPRESSURE).max())
                        .isBetween((double) ONE_BACKLOG_SAMPLE_INTERVAL_MS, (double) AWAIT_TIMEOUT.toMillis()));
    }

    @Test
    void aStoppedConsumer_endsItsBacklogSampler() {
        startConsumer(message -> {
        });
        String samplerThreadName = bindingDestination + "-backlog";
        await().atMost(AWAIT_TIMEOUT).until(() -> isThreadAlive(samplerThreadName));

        producer.stop();

        await().atMost(AWAIT_TIMEOUT).until(() -> !isThreadAlive(samplerThreadName));
    }

    @Test
    void aRestartedConsumer_samplesItsBacklogAgain() {
        startConsumer(message -> {
        });
        producer.stop();
        long samplesBeforeTheRestart = sampleCount(SolaceMessageMeterBinder.METER_NAME_QUEUE_SIZE);

        producer.start();

        await().atMost(AWAIT_TIMEOUT)
                .untilAsserted(() -> assertThat(sampleCount(SolaceMessageMeterBinder.METER_NAME_QUEUE_SIZE))
                        .isGreaterThan(samplesBeforeTheRestart));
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

    @Test
    void aConsumer_withoutMicrometer_startsNoBacklogSampler() {
        CountDownLatch handled = new CountDownLatch(1);
        startConsumer(message -> handled.countDown(), BINDING_NAME, Optional.empty());

        producer.onReceive(directMessage());

        await().atMost(AWAIT_TIMEOUT).until(() -> handled.getCount() == 0);
        assertThat(isThreadAlive(bindingDestination + "-backlog")).isFalse();
    }

    @Test
    void aConsumer_whoseBindingNameIsNotSetYet_stillHandsOverItsMessages() {
        CountDownLatch handled = new CountDownLatch(1);
        startConsumer(message -> handled.countDown(), null, Optional.of(meterAccessor()));

        producer.onReceive(directMessage());

        await().atMost(AWAIT_TIMEOUT)
                .alias("without a binding name the meters get no tag, but the message must still reach the handler")
                .until(() -> handled.getCount() == 0);
    }

    private void startConsumer(MessageHandler handler) {
        startConsumer(handler, BINDING_NAME, Optional.of(meterAccessor()));
    }

    private void startConsumer(MessageHandler handler, String bindingName, Optional<SolaceMeterAccessor> meterAccessor) {
        ExtendedConsumerProperties<SolaceConsumerProperties> consumerProperties =
                new ExtendedConsumerProperties<>(new SolaceConsumerProperties());
        consumerProperties.getExtension().setQualityOfService(QualityOfService.AT_MOST_ONCE);
        consumerProperties.setConcurrency(1);
        if (bindingName != null) {
            consumerProperties.populateBindingName(bindingName);
        }
        // A consumer of direct messages provisions nothing on the broker, so it needs no session.
        SolaceConsumerDestination consumerDestination = (SolaceConsumerDestination) new SolaceEndpointProvisioner(null, Optional.empty())
                .provisionConsumerDestination(bindingDestination, null, consumerProperties);

        DirectChannel outputChannel = new DirectChannel();
        outputChannel.subscribe(handler);

        producer = new JCSMPInboundTopicMessageProducer(consumerDestination, null, consumerProperties,
                new DefaultListableBeanFactory(), meterAccessor, Optional.empty(), NO_SUBSCRIPTIONS);
        producer.setOutputChannel(outputChannel);
        producer.afterPropertiesSet();
        producer.start();
    }

    private SolaceMeterAccessor meterAccessor() {
        SolaceMessageMeterBinder meterBinder = new SolaceMessageMeterBinder();
        meterBinder.bindTo(meterRegistry);
        return new SolaceMeterAccessor(meterBinder);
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

    private void awaitOneWaitingMessageSampled() {
        await().atMost(AWAIT_TIMEOUT)
                .untilAsserted(() -> assertThat(bindingMeter(SolaceMessageMeterBinder.METER_NAME_QUEUE_SIZE).max())
                        .isEqualTo(1));
    }

    private long sampleCount(String meterName) {
        DistributionSummary meter = meterRegistry.find(meterName)
                .tag(SolaceMessageMeterBinder.TAG_NAME, BINDING_NAME)
                .summary();
        return meter == null ? 0 : meter.count();
    }

    private DistributionSummary bindingMeter(String meterName) {
        DistributionSummary meter = meterRegistry.find(meterName)
                .tag(SolaceMessageMeterBinder.TAG_NAME, BINDING_NAME)
                .summary();
        assertThat(meter).as("meter %s of binding %s", meterName, BINDING_NAME).isNotNull();
        return meter;
    }

    private static BytesMessage directMessage() {
        return directMessage(UUID.randomUUID().toString());
    }

    private static BytesMessage directMessage(String payload) {
        BytesMessage message = JCSMPFactory.onlyInstance().createMessage(BytesMessage.class);
        message.setData(payload.getBytes(StandardCharsets.UTF_8));
        return message;
    }

    private static boolean isThreadAlive(String threadName) {
        return Thread.getAllStackTraces().keySet().stream()
                .anyMatch(thread -> thread.getName().equals(threadName));
    }
}
