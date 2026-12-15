# Changelog

All notable changes to this project will be documented in this file.

## [10.3.1] - 2026-12-15

### Fixed
- STTRS-3315: An application stopped while it still connected its Solace session, for instance a pod removed during its start, failed with `JCSMPFatalErrorException: Unexpected error occurred` or `JCSMPInterruptedException`, which looked like a broker or network error. It now fails with an `IllegalStateException` saying that connecting to the host was aborted because the connecting thread was interrupted, the session health shows the same message, and the thread keeps its interrupt. JCSMP still logs its own ERROR `Unexpected error occurred` from `TcpChannel` when the interrupt hits a pending TCP connect or a pending write of the login. A failed connect is no longer wrapped in two `RuntimeException`s; the JCSMP exception is the direct cause of the one that remains.

## [10.3.0] - 2026-12-13

### Added
- #199: A topic consumer (`qualityOfService: AT_MOST_ONCE`) records `solace.message.queue.size`, `solace.message.active.size`, `solace.message.queue.backpressure` and `solace.message.queue.wait.time` like a queue consumer, so the backlog that grows on its heap when the handler falls behind shows in the metrics. Messages held while the binding is paused count as waiting. Its worker threads are named `<binding destination>-<index>`, like those of a queue consumer. See [Solace Binder Metrics](API.md#solace-binder-metrics).

### Fixed
- #199: A topic consumer did not record `solace.message.processing.time` for a message whose hand-over to the binding threw an exception. It now records it for every message, and measures from the moment its worker thread takes the message, like a queue consumer.
- #199: Resuming a paused topic consumer queued the messages held during the pause behind those that arrived after the resume, and a second pause during that hand-over could pass a held message to the handler twice. The held messages now go to the workers before any message that arrives after the resume.
- #199: The worker threads of a topic consumer outlived its binding. They now end when the binding is unbound, once they have handed the messages already queued for them to the handler. Messages held by a paused binding are dropped at unbind.
- STTRS-3657: When the broker refused every copy of a failed message to the error queue, for instance because the error queue was full, the binder logged at INFO that the message would be re-queued. With auto-acknowledgement the binding has already accepted such a message, so it is lost. The binder now logs an error that names the error queue and the message, and [Error Queue Republishing](API.md#error-queue-republishing) describes when the message is lost and why the error queue must be monitored and drained. This change does not prevent the loss.
- STTRS-3674: A consumer binding whose watchdog did not stop within five seconds and was interrupted logged that interrupt as an ERROR `sleep interrupted`. The interrupt now ends the watchdog without an ERROR; the WARN that names the interrupted thread remains.

## [10.2.0] - 2026-12-04

### Changed
- Updated Spring Boot from 4.1.2 to 4.2.0 and Spring Cloud from 2025.1.4 to 2026.0.0.
- Updated spring-boot-starter-solace-client-config from 3.1.5 to 3.2.0.

## [10.1.0] - 2026-11-09

### Added
- #183: A `SolaceNonDurableQueueRecreatedEvent` application event tells an application that the broker dropped the temporary queue of an anonymous consumer binding while the binder was disconnected, and that the messages published in between are lost. See [Recreated Anonymous Consumer Queues](API.md#recreated-anonymous-consumer-queues).

## [10.0.0] - 2026-11-02

### Breaking Changes
- STTRS-3496: The binder no longer Java-serializes a payload or header that is not a native SMF type. A consumer that deserializes such bytes runs code from any class on its classpath, and Spring deprecated the `SerializationUtils.deserialize` that consumer relies on for exactly that reason. Such a payload, or such a header without `nonserializableHeaderConvertToString`, now makes the publish fail with a `MessagingException` that names the header, which goes to the producer's error channel. Java-serialized content from an older binder is still deserialized on receipt, so consumers can be upgraded before their producers. See [MIGRATION.md](MIGRATION.md).

### Changed
- STTRS-3496: A `contentType` header held as a `MimeType` is written as its String form, and the `deliveryAttempt` header of the inbound message is no longer forwarded, so the receiver of a message this binder publishes starts its own count.

### Fixed
- STTRS-2635: When the error queue producer could not be obtained, the warning named the id of the error message, which has none before it is sent. It now names the id of the message that failed.

## [9.6.1] - 2026-11-05

### Changed
- Updated Spring Boot from 4.1.1 to 4.1.2 and Spring Cloud from 2025.1.3 to 2025.1.4.
- Updated spring-boot-starter-solace-client-config from 3.1.3 to 3.1.4.

## [9.6.0] - 2026-10-28

### Added
- A constructor of `SolaceMessageChannelBinder` that takes the `JCSMPSessionProducerManager` and the `JCSMPInboundTopicMessageMultiplexer`, for binders that work on one session together.

### Changed
- Updated okhttp and logging-interceptor from 5.5.0 to 5.5.1.

### Fixed
- STTRS-3452: A queue consumer whose start failed kept its flow and receiver threads running. Spring Cloud Stream records such a binding as failed, so neither stopping nor pausing it reached that flow, and it went on taking messages from the queue until the session closed. A failed start now closes the flow, stops the receiver threads and drops the binding health indicator, and a flow delivers messages only once its queue subscriptions are in place. A stop on a thread that Spring's shutdown hook has interrupted, as happens to a context that is still starting, now waits for the receiver threads instead of forgetting them, so a restart can no longer revive them ([#168](https://github.com/SchweizerischeBundesbahnen/spring-cloud-stream-binder/issues/168)).
- STTRS-3449: Closing one Spring context no longer closes the JCSMP session of every other context in the JVM. The contexts share one cached session, and `SolaceMessageChannelBinder#destroy` closed it while `JCSMPSessionConfiguration` cleared the whole cache, so the others failed with `Producer is already closed this can never recover` or `Session is closed`. Each context now holds a share of the session and gives it back when it closes; the last one closes the session. A test suite that caches several contexts, or closes one with `@DirtiesContext`, was hit; an application with a single context was not.
- STTRS-3449: A binder whose last producer binding stops no longer closes the direct producer of every other binder on the same session. JCSMP hands all of them the one default producer of the session, and each binder managed it on its own. The binders of one session now share the `JCSMPSessionProducerManager` cached with the session.
- STTRS-3449: A topic consumer (`qualityOfService: AT_MOST_ONCE`) keeps receiving when another binder on the same session binds one, and a second binder can bind a topic consumer on a topic the first one consumes. Each binder fetched the default consumer of the session for itself and held its own topic subscriptions, so the second one took the consumer from the first, and the broker refused its subscription with `400: Subscription Already Exists`. The binders of one session now share the `JCSMPInboundTopicMessageMultiplexer` cached with the session.
- STTRS-3443: A health request that arrived while a consumer binding started or stopped could fail with a `ConcurrentModificationException`. The binding health indicators were kept in a `HashMap` that the health endpoint read while the binding added or removed its own entry. They are now kept in a `ConcurrentHashMap`, which can be read and changed at the same time.
- STTRS-3452: A queue consumer that stopped while a message was being processed could hand that message to the application up to `maxAttempts` times and then send it to the error channel, and with `autoBindErrorQueue` to the error queue. The flow closes on stop unless `drainTimeoutMs` is set, so the ack failed, whether the binder sent it after the handler or the handler sent it itself, and the retry covered the ack as well as the handler. Only the handler is retried now, and an ack that fails on a closed flow ends the retry. Such a message is left unacknowledged for the broker to redeliver, and is no longer rejected.

### Deprecated
- The constructor of `JCSMPInboundTopicMessageMultiplexer` that takes a `BeanFactory`, a meter accessor and a tracing proxy, and `createTopicMessageProducer` without them. Use the constructor that takes the session alone, and hand the binder's own bean factory, meter accessor and tracing proxy to `createTopicMessageProducer`.
- The constructors of `SolaceMessageChannelBinder` and `SolaceMessageChannelBinderConfiguration` that take a `Context`. Use the constructors without it. `SolaceMessageChannelBinder#destroy` no longer closes the session or destroys the context it is handed, whichever constructor built it: code that builds a binder by hand closes its own session and context. See [MIGRATION.md](MIGRATION.md).

## [9.5.2] - 2026-10-08

### Changed
- Updated spring-boot-starter-solace-client-config from 3.1.1 to 3.1.3, which brings sol-jcsmp 10.30.2 in place of 10.30.1.

### Fixed
- The release workflow builds with Maven 3.9 through the Maven wrapper. Under the Maven 3.10 of the GitHub runner,
  Maven Central refused the bundle, so 9.5.1 was tagged but never published; 9.5.2 is the same release.

## [9.5.0] - 2026-09-08

`/actuator/health` no longer carries a top-level `solaceBinder` component. It reported a connection it had never opened, so nothing could have depended on it; the Solace health is under `binders.solace` as before. See [MIGRATION.md](MIGRATION.md).

### Added (from upstream solace-spring-cloud)
- A `ProducerMessageHandlerCustomizer<JCSMPOutboundMessageHandler>` bean is now applied to every producer binding. Such a bean was previously created but never handed to the binder, so it silently did nothing. Ported from upstream solace-spring-cloud (#352).
- A `ConsumerEndpointCustomizer<MessageProducerSupport>` bean is now applied to every consumer binding, with the same defect and the same fix as its producer-side twin: the binder never called `setConsumerEndpointCustomizer`, so the bean was constructed and then dropped.
- STTRS-2996: A `null-payload` example. `solace_scst_nullPayload` is documented in `API.md` but no sample showed it, and it is the only way a consumer can tell a payload-less message from an empty one. The upstream Solace sample set covers it; this suite did not.

## [9.4.0] - 2026-08-28

### Changed
- STTRS-3295: The Solace connection health indicator no longer reports `UP` before a session has been connected. It starts as `UNKNOWN` with the detail `info: no session connected yet` and only turns `UP` once a JCSMP session is connected. A failed *initial* connect now reports `DOWN` together with the cause, where the indicator previously stayed at its optimistic `UP`. This makes a startup failure such as a DNS lookup that times out while the pod's node is still coming up visible on the health endpoint instead of only in the logs.
- Updated okhttp and logging-interceptor from 5.4.0 to 5.5.0.

### Fixed
- STTRS-3295: A binder context that reused a cached JCSMP session never marked its connection health as `UP`. The transition to `UP` moved from session creation to the session-cache lookup, so a reused session now reports the same health as a freshly created one.

## [9.3.1] - 2026-08-27

### Fixed
- STTRS-2707: The published jar now contains `META-INF/spring-configuration-metadata.json`. `annotationProcessorPaths` listed only Lombok, which switches javac to an explicit processor path and silently excluded `spring-boot-configuration-processor`, so no metadata was ever generated. IDEs now offer autocompletion, javadoc and default values for `spring.cloud.stream.solace.*` instead of flagging every binder property as unknown.

### Changed
- Update spring-boot-starter-parent from 4.1.0 to 4.1.1
- Update spring-cloud-dependencies from 2025.1.2 to 2025.1.3
- Update spring-boot-starter-solace-client-config from 3.1.0 to 3.1.1
- Updated swagger-annotations, swagger-core, swagger-models from 2.2.52 to 2.2.54
- Updated swagger-codegen-maven-plugin from 3.0.81 to 3.0.82

## [9.3.0] - 2026-08-11

### Added
- Added `sendRetryTimeoutMs` producer property (default `60000`). Failed synchronous publishes (`producer.send(...)`) are now retried with a 1 second back-off until this window elapses, after which the failure is re-thrown as an `org.springframework.messaging.MessagingException`. Set `sendRetryTimeoutMs: 0` to disable retrying and propagate failures immediately (previous behaviour).

### Changed
- Documented that `StreamBridge.send(...)` / the outbound message handler can throw an `org.springframework.messaging.MessagingException` (including in the binder examples). Producers must always catch it, even with `sendRetryTimeoutMs` enabled.

## [9.2.0] - 2026-06-25

### Added
- STTRS-3135: The partition key of consumed messages is now exposed on the Spring message under the `solace_scst_partitionKey` header (read from the Solace `JMSXGroupID` queue-partition-key property), mirroring the producer-side header. This lets consumers read each message's partition key, e.g. to implement per-partition ordering on the client side.
- STTRS-3135: Added the `partitionAware` consumer property (default `false`). When enabled with `concurrency > 1`, the binder dispatches messages to worker threads by partition key so that all messages sharing a partition key are processed sequentially by the same thread (per-partition ordering preserved) while different partition keys are processed in parallel. Defaults to `false`, preserving the previous shared-queue throughput behaviour.

### Changed
- Updated swagger-annotations, swagger-core, swagger-models from 2.2.51 to 2.2.52.

## [9.1.0] - 2026-06-19

### Added
- Added `defaultHeader` producer property to configure fallback values for outbound Solace headers.
- Added `drainTimeoutMs` consumer property for opt-in graceful shutdown: when set above `0`, a stopped consumer binding drains its in-flight messages and lets them be acknowledged before the Solace flow is closed. Defaults to `0` (disabled), preserving the previous immediate-close behaviour.

### Changed
- Update spring-boot-starter-parent from 4.0.2 to 4.1.0
- Update spring-cloud-dependencies from 2025.1.1 to 2025.1.2

## [9.0.2] - 2026-04-21

### Fixed
- Fixed non-persistent provisioning. Don't create a queue if the binding is configured as qualityOfService=AT_MOST_ONCE.

## [9.0.1] - 2026-04-21
### Changed
- Updated maven-compiler-plugin from 3.14.0 to 3.15.0
- Updated testcontainers-junit-jupiter, testcontainers-toxiproxy, testcontainers-solace from 2.0.3 to 2.0.4
- Updated swagger-annotations from 2.2.42 to 2.2.48
- Updated swagger-core from 2.2.43 to 2.2.48
- Updated swagger-models from 2.2.45 to 2.2.48
- Updated examples: testcontainers-solace.version from 2.0.3 to 2.0.4, maven-failsafe-plugin from 3.5.3 to 3.5.5

## [9.0.0] - 2026-02-23

### Breaking Changes
- **Watchdog**: Removed queue-size-based warnings (`urgentWarningMultiplier`, `timeBetweenWarningsS` properties removed)
- **Migration Required**: Users must switch to metrics-based backpressure monitoring

### Added
- **Configuration**: Added direction-specific client-flow window properties: consumer `subAckWindowSize` (inherits `SUB_ACK_WINDOW_SIZE`) and producer `pubAckWindowSize` (inherits `PUB_ACK_WINDOW_SIZE`). The broker queue `maxDeliveredUnackedMsgsPerFlow` limit still must be managed via SEMP or broker configuration.
- **Examples**: Added `max-unacknowledged-messages` and `programmatic-binding-control` examples to cover broker-managed backlog fairness tuning and programmatic binding lifecycle control.

### Changed
- **Watchdog**: Changed default `watchdogTimeoutMs` from 2000ms (2 seconds) to 300000ms (5 minutes)
- **Metrics**: Decoupled metric updates from deadlock detection timeout; metrics now update every 1 second
- **Documentation**: Transformed API.adoc to API.md
- **Examples**: Refined the example applications and READMEs so concurrency, manual acknowledgment, retry/redelivery, tracing, metrics, multi-binder, and OAuth2 samples reflect their actual runtime behavior and setup requirements.
- **Examples**: Standardized the remaining example publishers on 30 second TTLs and `solace_dmqEligible=true` so the code samples match the documented Solace header guidance.
- **Documentation**: Synchronized `doc/SPECIAL_HEADER.md` with the current `SolaceHeaders` and `SolaceBinderHeaders` definitions, including missing headers and corrected binder access semantics.
- **Documentation**: Expanded the Solace header and session-property docs with header defaults, discard indication guidance, timestamp/sequence/expiration availability notes, and the exclusivity of `solace_expiration` vs `solace_timeToLive`.
- **Examples**: Updated the headers, nonpersistent-messaging, and partitioned-queues samples so they reflect current header guidance and SEMP-based partitioned queue provisioning.

### Fixed
- **Examples**: The redelivery sample now demonstrates broker-level redelivery after exhausting local retries, the manual-ack sample explicitly disables auto-ack before accepting, and example tests now assert the behaviors their documentation describes.
- **Messaging**: Outbound message mapping now rejects messages that set both `solace_expiration` and `solace_timeToLive`.
- **Documentation**: Corrected the concurrency and partitioned-queue docs to state that the binder does not guarantee any processing order when `concurrency > 1`, including for partitioned queues.
- **Documentation**: Corrected the `subAckWindowSize` / `pubAckWindowSize` guidance across the API and examples to distinguish the binder's client-flow windows from the broker queue `maxDeliveredUnackedMsgsPerFlow` limit, which must be configured via SEMP / broker configuration.

### Removed
- **Configuration**: Removed `urgentWarningMultiplier` property (no longer used)
- **Configuration**: Removed `timeBetweenWarningsS` property (no longer used)
- **Configuration**: Removed `maxProcessingTimeMs` property (replaced by `watchdogTimeoutMs`)
- **Configuration**: Removed `selector` property (JMS selector syntax is no longer natively supported via JCSMP consumer flows)

### Migration Guide
Users upgrading from 8.0.x must:
1. Remove `urgentWarningMultiplier`, `timeBetweenWarningsS`, `maxProcessingTimeMs`, and `selector` from configuration
2. Set up metrics-based monitoring for backpressure detection
3. Configure Prometheus alerts based on `solace.message.queue.backpressure` metric

See API.md for detailed monitoring and migration guidance.

## [8.0.0] - 2026-02-19
### Changed
- Update Spring Boot parent to 4.0.2
- Update spring-cloud-dependenecies to 2025.1.1
- Retries now start counting at 0 instead of 1, so maxAttempts=0 means no retries

## [7.4.5] - 2026-02-10

### Fixed

- Fix health indicator must go down when provisioning of any endpoint fails

## [7.4.3] - 2026-01-06

### Fixed

- Fix message acknowledgment of large messages

### Changed

- Update dependencies
- Reducing header noise by excluding spring generates nonsense headers

## [7.4.3] - [7.4.1] - 2025-12-08

### Changed

- Update dependencies

## [7.4.0] - 2025-10-31

### Changed

- Added metric for message processing time on consuming binder side

## [7.3.0] - 2025-10-13

### Changed

- Removed warning logs for message being in progress for too long
- Added warnings for when queues are getting long based on concurrency

## [7.2.2] - 2025-10-07

### Changed

- Updated solace-java-spring-boot-autoconfigure to 5.5.0
- Updated swagger-annotations to 2.2.38
- Updated swagger-core to 2.2.37
- Updated swagger-models to 2.2.38
- Updated gson to 2.13.2

## [7.2.1] - 2025-09-18

### Fixed

- Fix header deserialisation for messages that passed the kafka bridge.

## [7.2.0] - 2025-09-04

### Added

- Added magic word to allow non-durable queues to be used with programmatic start

## [7.1.0] - 2025-09-04

### Fixed

- reapply the subscriptions to queues after reconnect to ensure they are present after the temporary queue has been removed during a long disconnect

### Added

- Add concurrent processing on exclusive queues and anonymous consumer groups

### Changed

- Updated sol-jcsmp to 10.28.1
- Updated solace-java-spring-boot-autoconfigure to 5.4.2
- Updated Spring Boot parent to 3.5.5
- Updated spring-boot-maven-plugin to 3.5.4
- Updated maven-javadoc-plugin to 3.11.2
- Updated maven-source-plugin to 3.3.1
- Updated central-publishing-maven-plugin to 0.8.0
- Updated swagger-codegen-maven-plugin to 3.0.71
- Updated build-helper-maven-plugin to 3.6.1
- Updated maven-failsafe-plugin to 3.5.3

## [7.0.3] - 2025-08-29

### Fixed

- Fix false positive "messages is still in progress" log warn message

### Changed

- Introduced log trace to get detail information about message processing times

## [7.0.2] - 2025-08-26

### Added

- New metric "oldest messages in the processing queue" that exposes the same age calculation used for WARN and ERROR log thresholds to monitoring systems

## [7.0.1] - 2025-08-04

### Fixed

- Updated sol-jcsmp to 10.27.3 from 10.27.2 to fix binary update on retransmitting a message can lead to corrupt message, finally provoking broker restart (EBP-1167)

### Changed

- Updated Spring Boot to 3.5.4 from 3.5.3
- Updated okhttp (okhttp3) to 5.1.0 from 4.12.0
- Updated logging-interceptor (okhttp3) to 5.1.0 from 4.12.0
- Updated swagger-annotations to 2.2.35 from 2.2.30
- Updated swagger-models to 2.2.35 from 2.2.30
- Updated swagger-codegen-maven-plugin to 3.0.71 from 3.0.69
- Updated spring-boot-maven-plugin to 3.5.4 from 3.5.3

## [7.0.0] - 2025-07-22

### Removed

- **BREAKING CHANGE**: Removed the `reconnectAttemptsUntilDown` feature from health check configuration
- Removed `SolaceSessionHealthProperties.reconnectAttemptsUntilDown` property

### Changed

- Health indicator now immediately reports `DOWN` status when connection is down or reconnecting
- Simplified health check behavior for more accurate connection state reporting

## [6.0.1] - 2025-06-16

### Fixed

- Improved restart/reconnection reliability with proper null checks and cleanup in flow receiver handling
- Enhanced flow receiver lifecycle management to ensure clean restarts

### Changed

- Increased default maxProcessingTimeMs from 1000ms to 2000ms
- Replaced the log.error with a log.warn

### Added

- New integration test for binder restart functionality (SolaceBinderRestartIT)

## [6.0.0] - 2025-06-15

### Changed

- **MAJOR VERSION UPGRADE**: Created a major release due to Spring Boot update which may introduce breaking changes
- Updated Spring Boot to 3.5.3 from 3.4.5
- Updated spring-boot-maven-plugin to 3.5.3
- Updated spring-cloud.version to 2025.0.0
- Updated sol-jcsmp to 10.27.2
- Updated solace-java-spring-boot-autoconfigure to 5.4.0
- Updated jakarta.annotation-api to 3.0.0
- Updated maven-gpg-plugin to 3.2.7
- Updated toxiproxy to 1.21.3
- Updated swagger-annotations, swagger-core, and swagger-models to 2.2.30
- Updated gson to 2.13.1
- Updated swagger-codegen-maven-plugin to 3.0.69
- Updated build-helper-maven-plugin to 3.6.1
- Updated maven-failsafe-plugin to 3.5.3

## [5.2.0] - 2025-09-18

### Added

- Added magic word to allow non-durable queues to be used with programmatic start

## [5.1.1] - 2025-09-18

### Fixed

- Fix header deserialisation for messages that passed the kafka bridge.

## [5.1.0] - 2025-09-05 - Backport from 7.1.0 all features and fixes

### Fixed

- reapply the subscriptions to queues after reconnect to ensure they are present after the temporary queue has been removed during a long disconnect
- Fix false positive "messages is still in progress" log warn message
- New metric "oldest messages in the processing queue" that exposes the same age calculation used for WARN and ERROR log thresholds to monitoring systems
- Improved restart/reconnection reliability with proper null checks and cleanup in flow receiver handling
- Enhanced flow receiver lifecycle management to ensure clean restarts
- Updated sol-jcsmp to 10.28.1 because of window size 0 and other fixed bugs

### Added

- Add concurrent processing on exclusive queues and anonymous consumer groups
- New integration test for binder restart functionality (SolaceBinderRestartIT)

### Changed

- Introduced log trace to get detail information about message processing times
- Health indicator now immediately reports `DOWN` status when connection is down or reconnecting
- Simplified health check behavior for more accurate connection state reporting
- Improved restart/reconnection reliability with proper null checks and cleanup in flow receiver handling
- Enhanced flow receiver lifecycle management to ensure clean restarts

## [5.0.10] - 2025-05-26

### Fixed

- updated sol-jcsmp to 27.0.1 to fix windows size 0 issue
- fix a NPE when Micrometer is not available

## [5.0.8] - 2025-04-15

### Feature

- meter for local queue and active processing

### Fixed

- exclude Source Data and Acknowledgement callback headers for producer
- backpressure but blocking the solace dispatcher thread

### Changed

- One flow per binding, multiple threads if concurrency is set, push from jcsmp library instead of polling
- Updated Libraries

## [5.0.7] - 2025-03-21

### Added

- logging of flowId on consumer and producer

### Changed

- One flow per binding, multiple threads if concurrency is set, push from jcsmp library instead of polling
- Updated Libraries

## [5.0.6] - 2025-02-07

### Fixed

- micrometer trace header on specified header field "traceparent"
- support @EnableTestBinder - do not load JCSMPSession if not needed
- support @DirtiesContext - clean JCSMPSession cache on destroy

## [5.0.5] - 2025-01-28

### Updated

- spring boot to 3.4.2
- spring cloud to 2024.0.0

### Fixed

- (solace/merged) DATAGO-69335: Fix for header having value of type byte[] or ByteArray (#338)
- (solace/merged) DATAGO-68275: fix SolaceErrorMessageHandler acknowledgmentCallback detection and error handling (#331)
- (solace/merged) DATAGO-82456: fix queueAdditionalSubscriptions when addDestinationAsSubscription=false (#325)
- (solace/merged) OAuth2 Login

## [5.0.3] - 2024-12-02

### Fixed

- Ensure subscriptions on temporary queues after reconnect
- Fix NPE when tracing is enabled and not tracing header on the message

## [5.0.2] - 2024-09-19

### Added

- Support for Micrometer Tracing

## [5.0.1] - 2024-07-29

### Added

- Support for tests without excluding Autoconfig

## [5.0.0] - 2024-07-28

### Added

- Large message support

### Changed

- Harmonized Logging to SLF4J

### Removed

- Batch processing
- Transactions on batch processing
- Pollable message sources
- TopicEndpoint

## [4.2.4] - 2024-07-22

### Changed

- Change Bean name of context to jcsmpContext to avoid name clashes with jooq

## [4.2.3] - 2024-07-19

### Added

- Cache JCSMPSessions and provide them as Bean to avoid multiple connections to the same broker.
- Add .editorconfig and reformat the whole code.

### Changed

- Bump versions to spring boot 3.3.2
- Bump versions to spring cloud 2023.0.3
- Bump versions of solace jcsmp to 10.24.1
- Use only Slf4j to log.

## [4.2.2] - 2024-07-04

### Changed

- Bump versions of solace jcsmp to 10.24.0

## [4.2.1] - 2024-06-24

### Changed

- Bump versions to spring boot 3.3.1

### Fixed

- Fix a bug when sending Direct Messages

## [4.2.0] - 2024-06-12

### Changed

- By Solace #290 migrate to producer bindings to use JCSMP producer flows
- By Solace #269 give consumer binding threads readable names
- By Solace #294 DATAGO-76828: add transacted producer support
- Bump versions to spring boot 3.3.0 and spring cloud 2023.0.2

## [4.0.1] - 2024-05-13

### Fixed

- Initialisation error of health indicator resulting in a NPE when checking /actuator/health too early.
- Exception on shutdown after trying to reconnect to the broker for some minutes.

## [4.0.0] - 2024-05-07

### Added

- Support for non-persistent publish and subscribe.
- Support for groups in direct subscription using #share subscription on topics. (https://docs.solace.com/Messaging/Direct-Msg/Direct-Messages.htm -> Shared Subscriptions )
- NACK Support for Consumer bindings (by solace https://github.com/SolaceProducts/solace-spring-cloud/pull/270).
- Reapply subscriptions on temporary queues after reconnect with more than 60 sec interruption.

### Fixed

- Startup error with anonymous queues when broker is under load  (fix: https://github.com/SolaceProducts/solace-spring-cloud/issues/266).

### Changed

- Flatten maven structure into a single project (no need for dependency management or starter).
- Upgrade dependencies:
    - spring-boot: 3.2.5
    - spring-cloud: 2023.0.1
    - sol-jcsmp: 10.23.0
    - others: to latest version
- Deprecated batch messaging processing.

### Removed

- git submodule: solace-integration-test-support (integrated into the test now).
- multimodule with starter (integrated into then main project).

## before 4.0.0

Check forked repository https://github.com/SolaceProducts/solace-spring-cloud
