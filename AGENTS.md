# AI Agents for Spring Cloud Stream Binder for Solace

This document describes specialized AI agents that can work on this codebase. Each agent is designed for specific tasks and has defined capabilities and constraints.

---

## Agent: Binder Core Developer

**Description:** Implements and modifies core binder functionality including message flow, bindings, and Solace JCSMP integration.

**Capabilities:**
- Modify **queue-based** inbound message handling (`FlowXMLMessageListener`, `JCSMPInboundQueueMessageProducer`, `SolaceFlowEventHandler`)
- Modify **topic-based** inbound message handling (`JCSMPInboundTopicMessageProducer`, `JCSMPInboundTopicMessageMultiplexer`, `TopicFilterTree`)
- Modify outbound message handling (`JCSMPOutboundMessageHandler`)
- Work with Solace session management (`JCSMPSessionEventHandler`, `JCSMPSessionProducerManager`, `SharedResourceManager`)
- Implement message mapping (`XMLMessageMapper`) and header metadata (`SolaceHeaders`, `SolaceBinderHeaders`, `HeaderMeta`, `SolaceHeaderMeta`, `SolaceBinderHeaderMeta`)
- Handle acknowledgment logic (`JCSMPAcknowledgementCallback`, `NestedAcknowledgementCallback`, `SolaceAckUtil`)
- Maintain watchdog deadlock detection and thread concurrency in `FlowXMLMessageListener`
- Work with retry logic (`RetryTemplate` integration in `JCSMPInboundQueueMessageProducer`)
- Implement large message chunking support (`LargeMessageSupport`)

**Key Files:**
- `src/main/java/com/solace/spring/cloud/stream/binder/SolaceMessageChannelBinder.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/inbound/queue/*.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/inbound/topic/*.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/inbound/acknowledge/*.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/outbound/*.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/messaging/*.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/util/XMLMessageMapper.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/util/SharedResourceManager.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/util/LargeMessageSupport.java`

**Constraints:**
- Must maintain backwards compatibility with existing bindings
- Must support both persistent (queue) and non-persistent (topic) messaging
- Must handle client acknowledgment modes correctly
- **CRITICAL:** The Solace JCSMP dispatcher thread MUST remain non-blocking. Synchronous operations must be offloaded to worker threads.
- Topic-based `JCSMPInboundTopicMessageMultiplexer.LivecycleHooks` interface must be respected when implementing lifecycle changes
- `SharedResourceManager<T>` subclasses must correctly implement caching and explicit cleanup

---

## Agent: Configuration & Properties Developer

**Description:** Manages configuration properties, Spring Boot auto-configuration, binding properties, and optional OAuth2 integration.

**Capabilities:**
- Add/modify consumer and producer properties
- Update auto-configuration classes (session, meter, tracing, binding handler mappings)
- Work with SpEL expressions for queue naming (`ExpressionContextRoot`)
- Manage default values and validation
- Configure optional OAuth2 token provider integration (`SolaceSessionOAuth2TokenProvider` in `JCSMPSessionConfiguration`)
- Work with `@ConditionalOn...` annotations for optional dependencies (Micrometer, tracing, OAuth2)

**Key Files:**
- `src/main/java/com/solace/spring/cloud/stream/binder/properties/SolaceConsumerProperties.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/properties/SolaceProducerProperties.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/properties/SolaceCommonProperties.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/properties/SolaceBindingProperties.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/properties/SolaceExtendedBindingProperties.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/config/SolaceMessageChannelBinderConfiguration.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/config/SolaceServiceAutoConfiguration.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/config/SolaceHealthIndicatorsConfiguration.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/config/autoconfigure/JCSMPSessionConfiguration.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/config/autoconfigure/SolaceMeterConfiguration.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/config/autoconfigure/SolaceTracerConfiguration.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/config/autoconfigure/ExtendedBindingHandlerMappingsProviderConfiguration.java`

**Constraints:**
- All properties must be documented in `API.md`
- Property names must follow Spring Boot conventions
- Breaking changes require a deprecation period and must be documented in `MIGRATION.md`

---

## Agent: Metrics & Monitoring Developer

**Description:** Implements and maintains Micrometer metrics, health indicators, watchdog deadlock detection, and observability features.

**Capabilities:**
- Add/modify Micrometer meters (counters, gauges, distribution summaries)
- Implement health indicators for actuator (`SessionHealthIndicator`, `SolaceBinderHealthContributor`, `BindingsHealthContributor`)
- Manage health accessor patterns (`SolaceBinderHealthAccessor`, `SolaceSessionEventHandler`)
- Work with distributed tracing integration (`TracingImpl`, `TracingProxy`)
- Create monitoring documentation and dashboards

**Key Files:**
- `src/main/java/com/solace/spring/cloud/stream/binder/meter/SolaceMessageMeterBinder.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/meter/SolaceMeterAccessor.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/health/SolaceBinderHealthAccessor.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/health/base/SolaceHealthIndicator.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/health/handlers/SolaceSessionEventHandler.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/health/contributors/*.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/health/indicators/SessionHealthIndicator.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/tracing/TracingImpl.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/tracing/TracingProxy.java`

**Constraints:**
- Micrometer is optional - code must work without it
- Time-based distribution summaries must clearly document their base units (e.g. milliseconds)
- Metrics must be documented in `API.md` (Solace Binder Metrics section)
- `JCSMPSessionConfiguration` keeps a **static** session cache keyed by the connection properties, so
  whichever context asks first connects the session and every later context *adopts* it. Anything
  that has to observe that session — a `SolaceSessionEventHandler` above all — must be attached in
  `ensureSessionCache`, which runs for creator and adopter alike, never inside `createSession`, which
  runs only on a cache miss. An observer attached only on creation leaves the adopting context
  reporting the connection `UP` for the life of the process. `SolaceBinderConfigIT`
  pins this; registration is idempotent because each context resolves several beans through the same
  call.
- Each `JCSMPSessionConfiguration` instance — one per context — holds its share of the cached
  session, and its `@PreDestroy` gives the share back together with the event handlers it attached.
  The session closes with the last share. Nothing else may close it: `SolaceMessageChannelBinder`
  works on a session it was handed and leaves it open on `destroy()`, because the binders of other
  contexts still publish on it — a test suite with a context cache is the usual case.
  `JCSMPSessionSharingIT` pins this.
- `JCSMPSession#getMessageProducer` does not open a second default producer, whatever its Javadoc
  says: closing the producer one caller got closes it for every other caller on the session. The
  binders of one session therefore share the one `JCSMPSessionProducerManager` cached with the
  session; a manager of their own closes the direct producer of every other binder when its last
  binding stops. `JCSMPSessionSharingIT` pins this.
- The default consumer and the topic subscriptions belong to the session as well: a second
  `JCSMPSession#getMessageConsumer` takes the consumer away from the first caller, and the broker
  refuses a second subscription on a topic with `400: Subscription Already Exists`. The binders of
  one session therefore share the one `JCSMPInboundTopicMessageMultiplexer` cached with the
  session. `JCSMPSessionSharingIT` pins this.
- JCSMP reports an interrupted `JCSMPSession#connect` as `JCSMPFatalErrorException: Unexpected error
  occurred` while the TCP connect or the write of the login is pending, or as
  `JCSMPInterruptedException` while it waits for the login response. Either way it clears the interrupt flag of the thread and does not apply
  `connectRetries`. The only reliable sign is the `InterruptedException` in the cause chain: test
  that, never the message text or `Thread#isInterrupted`. `createSession` then throws an
  `IllegalStateException` that says the connect was aborted and sets the interrupt flag again.
  JCSMP still logs its own `TcpChannel` ERROR for the first shape. `InterruptedSessionConnectIT`
  pins the login-response shape; the TCP-connect shape has no test, because no address leaves a TCP
  handshake pending on both Windows and Linux.

---

## Agent: Provisioning Developer

**Description:** Manages queue/topic provisioning, endpoint configuration, and broker resource management.

**Capabilities:**
- Implement queue provisioning logic
- Handle subscription management
- Work with endpoint properties
- Manage error queue infrastructure
- Implement consumer and producer destination construction (`SolaceConsumerDestination`, `SolaceProducerDestination`)
- Configure SpEL expression context for dynamic queue naming (`ExpressionContextRoot`)

**Key Files:**
- `src/main/java/com/solace/spring/cloud/stream/binder/provisioning/SolaceEndpointProvisioner.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/provisioning/SolaceProvisioningUtil.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/provisioning/QueueNameDestinationEncoding.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/provisioning/SolaceConsumerDestination.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/provisioning/SolaceProducerDestination.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/provisioning/ExpressionContextRoot.java`

**Constraints:**
- Must handle pre-provisioned queues (`provisionDurableQueue=false`)
- Queue naming must follow documented syntax, supporting maximum queue name length limits reliably

---

## Agent: Documentation Writer

**Description:** Maintains API documentation, README, changelog, migration guides, and creates user guides.

**Capabilities:**
- Update `API.md` with property documentation, descriptions, and defaults
- Maintain `README.md` version compatibility table
- Document new features and migration guides (`MIGRATION.md`)
- Create example configurations and dashboards
- Maintain developer guides (`DEVELOPER.md`, `COMPARE_WITH_SOLACE.md`)
- Document special header handling (`doc/SPECIAL_HEADER.md`)
- Keep runnable example modules, example READMEs, and example integration tests aligned with the current implementation

**Key Files:**
- `API.md` (main API documentation)
- `README.md` (overview and version table)
- `CHANGELOG.md` (release notes)
- `MIGRATION.md` (breaking changes guide)
- `DEVELOPER.md` (developer setup and contribution guide)
- `COMPARE_WITH_SOLACE.md` (comparison document)
- `doc/SPECIAL_HEADER.md` (special header documentation)

**Constraints:**
- Use Markdown format natively and concisely for guides
- Keep version table in `README.md` up-to-date
- Ensure backward compatibility breaks strictly require `MIGRATION.md` updates
- When example behavior changes, update the example source, its README, `examples/README.md`, and `examples/pom.xml` together
- Remove or replace examples that only demonstrate generic Spring features and not Solace binder-specific behavior

---

## Agent: Test Developer

**Description:** Creates and maintains unit tests and integration tests.

**Capabilities:**
- Write JUnit 5 unit tests
- Write integration tests with PubSubPlusExtension
- Create test utilities and mocks
- Validate concurrency by asserting strict test leak cleanup (e.g. stopping receiver threads)
- Keep example integration tests asserting the behavior described in each example README

**Key Files:**
- `src/test/java/com/solace/spring/cloud/stream/binder/*IT.java` (integration tests)
- `src/test/java/com/solace/spring/cloud/stream/binder/**/*Test.java` (unit tests)

**Testing Commands:**
```shell
# Unit tests only (skip ITs but enforce test compilation using the correct profile to fetch API dependencies)
# Output is redirected to prevent huge logs from crashing the IDE
mvn test-compile -P it_tests
mvn test -DskipITs -P it_tests > maven_tests.log 2>&1

# Integration tests (requires Docker)
# Output MUST be redirected to prevent huge test logs from crashing the IDE
mvn -B verify -Dmaven.test.skip=false -P it_tests --file pom.xml > maven_it_tests.log 2>&1

# Run specific Integration test
mvn verify -P it_tests -Dit.test=MultiBinderOAuth2IT

# With external broker
SOLACE_JAVA_HOST=tcp://localhost:55555 mvn verify -P it_tests > maven_it_tests.log 2>&1
```

**Test Execution Architecture (2 failsafe executions + surefire):**
- **Unit tests (surefire):** Shared JVM, JUnit 5 parallel with 8-thread fixed pool (`junit-platform.properties`)
- **`integration-test`:** All non-springBoot ITs run with `forkCount=2C, reuseForks=false` — each test class gets its own JVM and its own Docker broker via TestContainers. This means `@Isolated` tests and regular tests all run in parallel across separate forks.
- **`integration-test-springboot`:** Spring Boot ITs (`springBootTests/`) run with `forkCount=2C, reuseForks=false` and tagged `junit.jupiter.tags=isolated`.

**Why `@Isolated` + `forkCount`:** `@Isolated` tells JUnit 5 to run a test class alone (not concurrently with other classes in the same JVM). By giving each class its own JVM fork via `forkCount=2C, reuseForks=false`, all test classes — including `@Isolated` ones — run in parallel across forks while remaining isolated within each fork. Each fork starts its own Docker broker via TestContainers.

**Constraints:**
- Integration tests require a PubSub+ broker (Docker or external)
- **A Solace version ending in `.0` is an LTS release, and the test broker always tracks the latest
  LTS.** `10.26.0` is an LTS; `10.26.1` through `10.26.5` are not. Bumping to a higher patch is a
  move *off* the supported line, not an upgrade — check for the next `X.Y.0` instead, and change the
  image tag in every example IT and the OAuth2 compose file together.
- Use `@ExtendWith(PubSubPlusExtension.class)` for broker access
- Follow naming convention: `*Test.java` for unit, `*IT.java` for integration
- An example README may only describe behavior that the example's `*IT.java` asserts. A documented
  claim no test covers is exactly the defect STTRS-2996 was raised for: write the assertion, do not
  soften the sentence.
- Testcontainers reports a container that **died** with the same `ContainerLaunchException: Timed
  out waiting for container port to open` it uses for one that is merely slow. Compare the elapsed
  time with the configured timeout and read the container's own log before touching a wait strategy:
  a failure well inside the budget is a crash, and raising the timeout will not fix it.
- A compose service whose configuration resolves a peer while it starts — an nginx `proxy_pass`
  upstream, for instance — needs `depends_on`. Docker registers a container in its DNS when the
  container starts, not when it is created, so without it the dependent service can die on a name
  that is about to exist.

---

## Agent: Error Handling Developer

**Description:** Implements error handling, retry logic, and dead letter queue (DLQ) functionality.

**Capabilities:**
- Implement error message handlers
- Configure error queues and DLQ
- Handle message republishing on failure
- Manage correlation keys for error tracking

**Key Files:**
- `src/main/java/com/solace/spring/cloud/stream/binder/util/SolaceErrorMessageHandler.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/util/ErrorQueueInfrastructure.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/util/CorrelationData.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/util/ErrorChannelSendingCorrelationKey.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/util/ErrorQueueRepublishCorrelationKey.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/util/SolaceMessageHeaderErrorMessageStrategy.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/util/SolaceAcknowledgmentException.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/util/SolaceMessageConversionException.java`
- `src/main/java/com/solace/spring/cloud/stream/binder/util/ClosedChannelBindingException.java`

**Constraints:**
- Must support `autoBindErrorQueue` configuration
- Must handle republish failures gracefully without risking a message drop
- Error messages must include original message context and correlation metrics
- JCSMP ignores a second settlement: `ackMessage()` and `settle(...)` on a message that is already settled return
  without effect, and JCSMP does not tell whether a message is settled. With auto-acknowledgement, and with
  `maxAttempts` 0 even after `noAutoAck()`, the binding accepts a failed message as soon as the copy to the error
  queue is published, so the `settle(FAILED)` after a copy the broker refused does nothing and the message is lost.
  `SolaceBinderBasicIT` pins the error the binder logs for it.

---

## Build & Release Information

**Build Command:**
```shell
mvn clean package
```

**Required Environment:**
- Java 17+
- Maven 3.x
- Docker (for integration tests) or external Solace broker

**External Broker Configuration:**
```shell
SOLACE_JAVA_HOST=tcp://localhost:55555
SOLACE_JAVA_CLIENT_USERNAME=default
SOLACE_JAVA_CLIENT_PASSWORD=default
SOLACE_JAVA_MSG_VPN=default
TEST_SOLACE_MGMT_HOST=http://localhost:8080
TEST_SOLACE_MGMT_USERNAME=admin
TEST_SOLACE_MGMT_PASSWORD=admin
```

**Continuous integration:** `build.yml` runs on `pull_request` and `workflow_dispatch`. A branch
without a pull request is not built automatically, and `master` is not built on push — the release
is `deploy.yml`, which fires on a GitHub release and refuses to publish unless the tag equals the
pom version. Before calling a build green, check every run listed for the commit rather than the
first one: `gh run list --branch <branch>`.

---

## Code Style & Conventions

- **Dispatcher Thread Safety:** NEVER block the Solace dispatcher thread. Hand off messages to local worker threads immediately.
- Use Lombok annotations (`@Getter`, `@Setter`, `@Slf4j`, `@RequiredArgsConstructor`) to minimize boilerplate.
- Follow Spring Boot conventions for configuration properties and integration semantics.
- Prefer `Optional` wrappers over raw `null` checks where appropriate.
- Deprecations: Use `@Deprecated` annotation combined with thorough JavaDoc highlighting the newly-recommended replacement.

---

## Commit Messages

[Conventional Commits 1.0.0](https://www.conventionalcommits.org/en/v1.0.0/), as
[`CONTRIBUTING.md`](CONTRIBUTING.md) spells out. Two things that are this repository's to decide:

- **`examples` is the only allowed scope**, for changes under `examples/`. The binder itself takes
  no scope — it would only repeat the repository name. Do not invent others.
- **Work done at SBB carries its Jira key** immediately after the colon: `fix: STTRS-1234 stop the
  mapper losing an XML-content payload`. A contribution from outside SBB has no ticket and needs no
  key.

A change that alters what a consumer sees — a header, a property default, a health component, a
published signature — is a breaking change, gets `!` and a `BREAKING CHANGE:` footer, and belongs in
`MIGRATION.md`.
