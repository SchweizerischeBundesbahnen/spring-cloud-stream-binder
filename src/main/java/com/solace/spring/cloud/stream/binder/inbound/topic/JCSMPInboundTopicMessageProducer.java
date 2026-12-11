package com.solace.spring.cloud.stream.binder.inbound.topic;

import com.solace.spring.cloud.stream.binder.meter.SolaceMeterAccessor;
import com.solace.spring.cloud.stream.binder.properties.SolaceConsumerProperties;
import com.solace.spring.cloud.stream.binder.provisioning.SolaceConsumerDestination;
import com.solace.spring.cloud.stream.binder.tracing.TracingProxy;
import com.solace.spring.cloud.stream.binder.util.XMLMessageMapper;
import com.solacesystems.jcsmp.BytesXMLMessage;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.cloud.stream.binder.ExtendedConsumerProperties;
import org.springframework.integration.acks.AcknowledgmentCallback;
import org.springframework.integration.context.OrderlyShutdownCapable;
import org.springframework.integration.core.Pausable;
import org.springframework.integration.endpoint.MessageProducerSupport;
import org.springframework.messaging.Message;
import org.springframework.util.CollectionUtils;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Hands the direct messages of one consumer binding with {@code qualityOfService: AT_MOST_ONCE} to its worker threads.
 * <p>
 * Nothing slows the broker down when the handler falls behind: the messages wait on the heap, in a worker queue
 * without a bound. The backlog meters, recorded every second, are what shows that queue growing.
 */
@Slf4j
@Setter
public class JCSMPInboundTopicMessageProducer extends MessageProducerSupport implements OrderlyShutdownCapable, Pausable {
    private static final Duration BACKLOG_SAMPLING_INTERVAL = Duration.ofSeconds(1);

    private final String id = UUID.randomUUID().toString();
    private final SolaceConsumerDestination consumerDestination;
    private final String group;
    private final ExtendedConsumerProperties<SolaceConsumerProperties> consumerProperties;
    private final AtomicBoolean paused = new AtomicBoolean(false);
    private final Optional<SolaceMeterAccessor> solaceMeterAccessor;
    private final Optional<TracingProxy> tracingProxy;
    private final ThreadPoolExecutor executorService;
    private final JCSMPInboundTopicMessageMultiplexer.LivecycleHooks livecycleHooks;
    private final XMLMessageMapper xmlMessageMapper = new XMLMessageMapper();
    private final Queue<ReceivedMessage> pauseQueue = new ConcurrentLinkedQueue<>();
    private final Object pauseAndResumeLock = new Object();
    private final AtomicInteger waitingMessageCount = new AtomicInteger();
    private final AtomicInteger activeMessageCount = new AtomicInteger();
    private final AtomicReference<ScheduledExecutorService> backlogSampler = new AtomicReference<>();
    private final AcknowledgmentCallback noop = status -> {
    };

    public JCSMPInboundTopicMessageProducer(SolaceConsumerDestination consumerDestination,
                                            String group,
                                            ExtendedConsumerProperties<SolaceConsumerProperties> consumerProperties,
                                            BeanFactory beanFactory,
                                            Optional<SolaceMeterAccessor> solaceMeterAccessor,
                                            Optional<TracingProxy> tracingProxy,
                                            JCSMPInboundTopicMessageMultiplexer.LivecycleHooks livecycleHooks) {
        this.consumerDestination = consumerDestination;
        this.group = group;
        this.consumerProperties = consumerProperties;
        setBeanFactory(beanFactory);
        this.solaceMeterAccessor = solaceMeterAccessor;
        this.tracingProxy = tracingProxy;
        int concurrency = Math.max(1, consumerProperties.getConcurrency());
        this.executorService = new ThreadPoolExecutor(concurrency, concurrency, 0L, TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(), workerThreadFactory(consumerDestination.getBindingDestinationName()),
                new ThreadPoolExecutor.DiscardPolicy());
        this.livecycleHooks = livecycleHooks;
    }

    private static ThreadFactory workerThreadFactory(String bindingDestinationName) {
        ThreadFactory defaultThreadFactory = Executors.defaultThreadFactory();
        AtomicInteger nextWorkerIndex = new AtomicInteger();
        return runnable -> {
            Thread worker = defaultThreadFactory.newThread(runnable);
            worker.setName(bindingDestinationName + "-" + nextWorkerIndex.getAndIncrement());
            return worker;
        };
    }

    public void onReceive(final BytesXMLMessage msg) {
        waitingMessageCount.incrementAndGet();
        dispatch(new ReceivedMessage(System.nanoTime(), msg));
    }

    private void dispatch(ReceivedMessage receivedMessage) {
        if (!this.paused.get()) {
            executorService.execute(receivedMessage);
            return;
        }
        pauseQueue.add(receivedMessage);
        boolean resumedBeforeTheMessageWasHeld = !this.paused.get();
        if (resumedBeforeTheMessageWasHeld) {
            handOverHeldMessages();
        }
    }

    private void handOverHeldMessages() {
        ReceivedMessage heldMessage = pauseQueue.poll();
        while (heldMessage != null) {
            executorService.execute(heldMessage);
            heldMessage = pauseQueue.poll();
        }
    }

    private void process(ReceivedMessage receivedMessage) {
        long startNanos = System.nanoTime();
        waitingMessageCount.decrementAndGet();
        activeMessageCount.incrementAndGet();
        try {
            recordWaitTime(startNanos - receivedMessage.receivedNanos);
            handToConsumer(receivedMessage.message);
        } catch (Exception ex) {
            log.error("Failed to hand a message of binding {} to its handler", consumerProperties.getBindingName(), ex);
        } finally {
            activeMessageCount.decrementAndGet();
            recordProcessingTime(System.nanoTime() - startNanos);
        }
    }

    private void handToConsumer(BytesXMLMessage msg) {
        Message<?> message;
        // since the BytesXMLMessage is not thread safe we can't access it with multiple threads and therefore need a lock to avoid race conditions
        synchronized (msg) {
            message = xmlMessageMapper.map(msg, noop, consumerProperties.getExtension());
        }
        Consumer<Message<?>> sendToCustomerConsumer = this::sendMessage;
        if (tracingProxy.isPresent() && msg.getProperties() != null && tracingProxy.get().hasTracingHeader(msg.getProperties())) {
            sendToCustomerConsumer = tracingProxy.get().wrapInTracingContext(msg.getProperties(), sendToCustomerConsumer);
        }
        sendToCustomerConsumer.accept(message);
        solaceMeterAccessor.ifPresent(meterAccessor -> meterAccessor.recordMessage(consumerProperties.getBindingName(), msg));
    }

    private void recordWaitTime(long waitNanos) {
        String bindingName = consumerProperties.getBindingName();
        if (bindingName == null) {
            return;
        }
        solaceMeterAccessor.ifPresent(meterAccessor ->
                meterAccessor.recordMessageQueueWaitTime(bindingName, TimeUnit.NANOSECONDS.toMillis(waitNanos)));
    }

    private void recordProcessingTime(long processingNanos) {
        String bindingName = consumerProperties.getBindingName();
        if (bindingName == null) {
            return;
        }
        solaceMeterAccessor.ifPresent(meterAccessor ->
                meterAccessor.recordMessageProcessingTimeDuration(bindingName, TimeUnit.NANOSECONDS.toMillis(processingNanos)));
    }

    private void recordBacklog(SolaceMeterAccessor meterAccessor) {
        String bindingName = consumerProperties.getBindingName();
        if (bindingName == null) {
            return;
        }
        try {
            meterAccessor.recordQueueSize(bindingName, waitingMessageCount.get());
            meterAccessor.recordActiveMessages(bindingName, activeMessageCount.get());
            meterAccessor.recordQueueBackpressure(bindingName, TimeUnit.NANOSECONDS.toMillis(longestWaitNanos()));
        } catch (RuntimeException e) {
            log.error("Failed to record the backlog of binding {}", bindingName, e);
        }
    }

    private long longestWaitNanos() {
        long nowNanos = System.nanoTime();
        long longestWaitNanos = 0;
        if (executorService.getQueue().peek() instanceof ReceivedMessage oldestQueued) {
            longestWaitNanos = Math.max(longestWaitNanos, nowNanos - oldestQueued.receivedNanos);
        }
        ReceivedMessage oldestHeld = pauseQueue.peek();
        if (oldestHeld != null) {
            longestWaitNanos = Math.max(longestWaitNanos, nowNanos - oldestHeld.receivedNanos);
        }
        return longestWaitNanos;
    }

    public Set<String> getAllTopics() {
        Set<String> topics = new HashSet<>();
        String prefix = "";
        if (!StringUtils.isEmpty(this.group)) {
            if (this.group.contains("/")) {
                log.warn("group contains invalid characters /, it will be replaced with -: {}", this.group);
            }
            prefix = "#share/" + this.group.replaceAll("/", "-") + "/";
        }
        topics.add(prefix + consumerDestination.getBindingDestinationName());
        if (!CollectionUtils.isEmpty(consumerDestination.getAdditionalSubscriptions())) {
            for (String additionalSubscription : consumerDestination.getAdditionalSubscriptions()) {
                topics.add(prefix + additionalSubscription);
            }
        }
        return topics;
    }

    @Override
    protected void doStart() {
        if (isRunning()) {
            log.warn(String.format("Nothing to do. Inbound message channel adapter %s is already running", id));
            return;
        }
        this.livecycleHooks.start(this);
        solaceMeterAccessor.ifPresent(this::startBacklogSampler);
    }

    private void startBacklogSampler(SolaceMeterAccessor meterAccessor) {
        String samplerThreadName = consumerDestination.getBindingDestinationName() + "-backlog";
        ScheduledExecutorService sampler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread samplerThread = new Thread(runnable, samplerThreadName);
            samplerThread.setDaemon(true);
            return samplerThread;
        });
        long intervalMs = BACKLOG_SAMPLING_INTERVAL.toMillis();
        sampler.scheduleAtFixedRate(() -> recordBacklog(meterAccessor), intervalMs, intervalMs, TimeUnit.MILLISECONDS);
        backlogSampler.set(sampler);
    }

    @Override
    protected void doStop() {
        if (!isRunning()) return;
        try {
            this.livecycleHooks.stop(this);
        } finally {
            stopBacklogSampler();
        }
    }

    private void stopBacklogSampler() {
        ScheduledExecutorService sampler = backlogSampler.getAndSet(null);
        if (sampler != null) {
            sampler.shutdownNow();
        }
    }

    /**
     * Stops the binding for good. The worker threads hand the messages already queued for them to the handler, and
     * then end. Messages held while the binding is paused are dropped.
     */
    @Override
    public void destroy() {
        try {
            super.destroy();
        } finally {
            executorService.shutdown();
        }
    }

    @Override
    public int beforeShutdown() {
        this.stop();
        return 0;
    }

    @Override
    public int afterShutdown() {
        return 0;
    }

    @Override
    public void pause() {
        log.info(String.format("Pausing inbound adapter %s", id));
        synchronized (pauseAndResumeLock) {
            paused.set(true);
        }
    }

    /**
     * Resumes the delivery to the handler. The messages held during the pause go to the worker threads before any
     * message that arrives after this call returns.
     */
    @Override
    public void resume() {
        log.info(String.format("Resuming inbound adapter %s", id));
        synchronized (pauseAndResumeLock) {
            handOverHeldMessages();
            paused.set(false);
            handOverHeldMessages();
        }
    }

    @Override
    public boolean isPaused() {
        return paused.get();
    }

    /**
     * A direct message that waits for a worker thread, with the moment it reached this consumer. A message held while
     * the binding is paused keeps that moment, so the time it waits includes the pause.
     */
    private final class ReceivedMessage implements Runnable {
        private final long receivedNanos;
        private final BytesXMLMessage message;

        private ReceivedMessage(long receivedNanos, BytesXMLMessage message) {
            this.receivedNanos = receivedNanos;
            this.message = message;
        }

        @Override
        public void run() {
            process(this);
        }
    }
}
