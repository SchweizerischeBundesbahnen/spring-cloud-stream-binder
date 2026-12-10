package com.solace.spring.cloud.stream.binder.properties;

import com.solace.spring.cloud.stream.binder.util.QualityOfService;
import com.solacesystems.jcsmp.EndpointProperties;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

import static com.solace.spring.cloud.stream.binder.properties.SolaceExtendedBindingProperties.DEFAULTS_PREFIX;

@Getter
@Setter
@SuppressWarnings("ConfigurationProperties")
@ConfigurationProperties(DEFAULTS_PREFIX + ".consumer")
public class SolaceConsumerProperties extends SolaceCommonProperties {

    /**
     * An array of additional topic subscriptions to be applied on the consumer group queue.
     * These subscriptions may also contain wildcards.
     */
    private String[] queueAdditionalSubscriptions = new String[0];

    /**
     * A SpEL expression for creating the consumer group’s queue name.
     * Modifying this can cause naming conflicts between the queue names of consumer groups.
     * While the default SpEL expression will consistently return a value adhering to <<Generated Queue Name Syntax>>,
     * directly using the SpEL expression string is not supported. The default value for this config option is subject to change without notice.
     */
    private String queueNameExpression = "'scst/' + (isAnonymous ? 'an/' : 'wk/') + (group?.trim() + '/') + 'plain/' + destination.trim().replaceAll('[*>]', '_')";



    // Error Queue Properties ---------
    /**
     * Whether to automatically create a durable error queue to which messages will be republished when message processing failures are encountered.
     * Only applies once all internal retries have been exhausted.
     */
    private boolean autoBindErrorQueue = false;
    /**
     * Whether to provision durable queues for error queues when autoBindErrorQueue is true.
     * This should only be set to false if you have externally pre-provisioned the required queue on the message broker.
     */
    private boolean provisionErrorQueue = true;
    /**
     * A SpEL expression for creating the error queue’s name.
     * Modifying this can cause naming conflicts between the error queue names.
     * While the default SpEL expression will consistently return a value adhering to <<Generated Queue Name Syntax>>,
     * directly using the SpEL expression string is not supported. The default value for this config option is subject to change without notice.
     */
    private String errorQueueNameExpression = "'scst/error/' + (isAnonymous ? 'an/' : 'wk/') + (group?.trim() + '/') + 'plain/' + destination.trim().replaceAll('[*>]', '_')";

    /**
     * Maximum number of attempts to publish the copy of a failed message to the error queue.
     * When the broker refuses all of them, the message is lost if the binding has already accepted it.
     */
    private long errorQueueMaxDeliveryAttempts = 3;
    /**
     * Access type for the error queue.
     */
    private int errorQueueAccessType = EndpointProperties.ACCESSTYPE_NONEXCLUSIVE;
    /**
     * Permissions for the error queue.
     */
    private int errorQueuePermission = EndpointProperties.PERMISSION_CONSUME;
    /**
     * If specified, whether to notify sender if a message fails to be enqueued to the error queue.
     */
    private Integer errorQueueDiscardBehaviour = null;
    /**
     * Sets the maximum message redelivery count on the error queue. (Zero means retry forever).
     */
    private Integer errorQueueMaxMsgRedelivery = null;
    /**
     * Maximum message size for the error queue.
     */
    private Integer errorQueueMaxMsgSize = null;
    /**
     * Message spool quota for the error queue.
     */
    private Integer errorQueueQuota = null;
    /**
     * Whether the error queue respects Message TTL.
     */
    private Boolean errorQueueRespectsMsgTtl = null;
    /**
     * The eligibility for republished messages to be moved to a Dead Message Queue.
     */
    private Boolean errorMsgDmqEligible = null;
    /**
     * The number of milliseconds before republished messages are discarded or moved to a Dead Message Queue.
     */
    private Long errorMsgTtl = null;
    /**
     * Indicated if messages should be consumed using a queue or directly via topic.
     */
    private QualityOfService qualityOfService = QualityOfService.AT_LEAST_ONCE;


    /**
     * Time in milliseconds before a long-running message processing thread is logged as a warning.
     * This is used to detect potential deadlocks or stuck threads.
     * A warning is logged once per message when processing time exceeds this threshold.
     * Default: 300000 (5 minutes)
     */
    private long watchdogTimeoutMs = 300000;

    /**
     * Time in milliseconds that {@code doStop()} waits for in-flight messages to be processed and
     * settled before the Solace flow is closed (graceful shutdown of the consumer binding).
     * <p>0 (the default) disables draining: shutdown closes the flow immediately, exactly as it did
     * before this feature existed — no behavioural change and no performance impact unless opted in.
     * When set {@literal >} 0, keep the value below the deployment shutdown budget (Kubernetes
     * {@code terminationGracePeriodSeconds} / Spring {@code spring.lifecycle.timeout-per-shutdown-phase}).
     */
    private long drainTimeoutMs = 0;

    /**
     * Opt-in: preserve per-partition message ordering when consuming a Solace partitioned queue with
     * {@code concurrency > 1}.
     * <p>When {@code true}, each received message is dispatched to a worker thread based on its Solace
     * partition key (the {@code JMSXGroupID} queue-partition-key message property): all messages that
     * share a partition key are handled by the same worker thread, so they are processed sequentially
     * in receive order, while messages with different partition keys are still processed in parallel.
     * Concretely, the single shared worker queue is replaced by one dedicated worker queue per worker
     * thread and a message is routed to {@code floorMod(partitionKey.hashCode(), concurrency)}.
     * Messages without a partition key carry no ordering constraint and are distributed round-robin
     * across the worker threads.
     * <p>When {@code false} (the default), every worker thread competes for every message from a
     * single shared queue: maximum throughput but no per-partition ordering guarantee — exactly the
     * behaviour from before this feature existed.
     * <p>Has no effect when {@code concurrency == 1} (a single worker thread already preserves order).
     */
    private boolean partitionAware = false;
    // ------------------------

    /**
     * The list of headers to exclude when converting consumed Solace message to Spring message.
     */
    private List<String> headerExclusions = new ArrayList<>();

    /**
     * Maps to the client-side {@code ConsumerFlowProperties.setTransportWindowSize(int)} value.
     * This is the JCSMP subscribe acknowledgment window size: how many messages may be in flight on the wire for this
     * consumer flow at the same time before acknowledgements advance the receive window.
     *
     * When unset, the flow inherits the session-level {@code JCSMPProperties.SUB_ACK_WINDOW_SIZE} default.
     *
     * It does not provision or modify the broker queue's "Maximum Delivered Unacknowledged Messages per Flow"
     * setting ({@code maxDeliveredUnackedMsgsPerFlow}); that broker-side value must be configured via SEMP
     * or equivalent broker configuration.
     *
     * Default: null (inherit {@code JCSMPProperties.SUB_ACK_WINDOW_SIZE})
     */
    private Integer subAckWindowSize;


    /**
     * The Ack timer in milliseconds for the consumer flow.
     * Used for grouping acknowledgements.
     */
    private Integer flowAckTimerInMsecs;

    /**
     * The Ack threshold for the consumer flow.
     */
    private Integer flowAckThreshold;

    /**
     * The windowed Ack max size for the consumer flow.
     */
    private Integer flowWindowedAckMaxSize;
}
