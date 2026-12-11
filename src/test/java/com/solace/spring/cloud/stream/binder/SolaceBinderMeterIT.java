package com.solace.spring.cloud.stream.binder;

import community.solace.spring.boot.starter.solaceclientconfig.SolaceJavaAutoConfiguration;
import com.solace.spring.cloud.stream.binder.config.autoconfigure.SolaceMeterConfiguration;
import com.solace.spring.cloud.stream.binder.meter.SolaceMessageMeterBinder;
import com.solace.spring.cloud.stream.binder.meter.SolaceMeterAccessor;
import com.solace.spring.cloud.stream.binder.properties.SolaceConsumerProperties;
import com.solace.spring.cloud.stream.binder.properties.SolaceProducerProperties;
import com.solace.spring.cloud.stream.binder.test.junit.extension.SpringCloudStreamExtension;
import com.solace.spring.cloud.stream.binder.test.spring.ConsumerInfrastructureUtil;
import com.solace.spring.cloud.stream.binder.test.spring.MessageGenerator;
import com.solace.spring.cloud.stream.binder.test.spring.SpringCloudStreamContext;
import com.solace.spring.cloud.stream.binder.test.spring.configuration.TestMeterRegistryConfiguration;
import com.solace.spring.cloud.stream.binder.test.util.SimpleJCSMPEventHandler;
import com.solace.spring.cloud.stream.binder.test.util.SolaceTestBinder;
import com.solace.spring.cloud.stream.binder.util.QualityOfService;
import com.solace.test.integration.junit.jupiter.extension.ExecutorServiceExtension;
import com.solace.test.integration.junit.jupiter.extension.ExecutorServiceExtension.ExecSvc;
import com.solace.test.integration.junit.jupiter.extension.PubSubPlusExtension;
import com.solace.test.integration.semp.v2.SempV2Api;
import com.solace.test.integration.semp.v2.config.model.ConfigMsgVpnQueueSubscription;
import com.solacesystems.jcsmp.Queue;
import com.solacesystems.jcsmp.*;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.RandomStringUtils;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junitpioneer.jupiter.cartesian.CartesianTest;
import org.junitpioneer.jupiter.cartesian.CartesianTest.Values;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.cloud.stream.binder.Binding;
import org.springframework.cloud.stream.binder.ExtendedConsumerProperties;
import org.springframework.cloud.stream.binder.ExtendedProducerProperties;
import org.springframework.cloud.stream.config.BindingProperties;
import org.springframework.integration.channel.DirectChannel;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageHeaders;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.util.MimeTypeUtils;

import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static com.solace.spring.cloud.stream.binder.test.util.RetryableAssertions.retryAssert;
import static com.solace.spring.cloud.stream.binder.test.util.SolaceSpringCloudStreamAssertions.isValidMessageSizeMeter;
import static org.assertj.core.api.Assertions.assertThat;

@Slf4j
@SpringJUnitConfig(classes = {
        TestMeterRegistryConfiguration.class,
        SolaceJavaAutoConfiguration.class,
        SolaceMeterConfiguration.class},
        initializers = ConfigDataApplicationContextInitializer.class)
@ExtendWith(ExecutorServiceExtension.class)
@ExtendWith(PubSubPlusExtension.class)
@ExtendWith(SpringCloudStreamExtension.class)
public class SolaceBinderMeterIT {

    @BeforeAll
    static void beforeAll(@Autowired SolaceMessageMeterBinder messageMeterBinder,
                          @Autowired MeterRegistry meterRegistry) {
        messageMeterBinder.bindTo(meterRegistry);
    }

    @BeforeEach
    void setUp(@Autowired SolaceMeterAccessor solaceMeterAccessor,
               SpringCloudStreamContext context) throws NoSuchFieldException, IllegalAccessException {
        SolaceMessageChannelBinder binder = context.getBinder().getBinder();
        Field solaceBinderHealthAccessorField = binder.getClass().getDeclaredField("solaceMeterAccessor");
        solaceBinderHealthAccessorField.setAccessible(true);
        solaceBinderHealthAccessorField.set(binder, Optional.of(solaceMeterAccessor));
    }

    @CartesianTest(name = "[{index}] channelType={0}")
    public <T> void testConsumerMeters(
            @Values(classes = {DirectChannel.class}) Class<T> channelType,
            @Autowired SimpleMeterRegistry meterRegistry,
            JCSMPSession jcsmpSession,
            SpringCloudStreamContext context,
            @ExecSvc(scheduled = true, poolSize = 1) ScheduledExecutorService executorService) throws Exception {
        SolaceTestBinder binder = context.getBinder();
        ConsumerInfrastructureUtil<T> consumerInfrastructureUtil = context.createConsumerInfrastructureUtil(channelType);

        T moduleInputChannel = consumerInfrastructureUtil.createChannel(
                RandomStringUtils.randomAlphanumeric(100),
                new BindingProperties());

        String destination0 = RandomStringUtils.randomAlphanumeric(10);

        ExtendedConsumerProperties<SolaceConsumerProperties> consumerProperties = context.createConsumerProperties();
        Binding<T> consumerBinding = consumerInfrastructureUtil.createBinding(binder,
                destination0, RandomStringUtils.randomAlphanumeric(10), moduleInputChannel, consumerProperties);

        int numMessages = 1;
        List<XMLMessage> messages = IntStream.range(0, numMessages)
                .mapToObj(i -> JCSMPFactory.onlyInstance().createMessage(BytesMessage.class))
                .peek(m -> {
                    byte[] data = UUID.randomUUID().toString().getBytes();
                    m.setData(data);
                    assertThat(m)
                            .extracting(XMLMessage::getAttachmentContentLength)
                            .as("Message has an attachment length")
                            .isEqualTo(data.length);
                })
                .peek(m -> {
                    byte[] bytes = UUID.randomUUID().toString().getBytes();
                    m.writeBytes(bytes);
                    assertThat(m)
                            .extracting(XMLMessage::getContentLength)
                            .as("Message has a content length")
                            .isEqualTo(bytes.length);
                })
                .peek(m -> {
                    m.setProperties(JCSMPFactory.onlyInstance().createMap());
                    try {
                        m.getProperties().putString(UUID.randomUUID().toString(), UUID.randomUUID().toString());
                    } catch (SDTException e) {
                        throw new RuntimeException(e);
                    }
                })
                .collect(Collectors.toList());

        context.binderBindUnbindLatency();
        consumerProperties.populateBindingName(consumerBinding.getBindingName());

        consumerInfrastructureUtil.subscribe(moduleInputChannel, executorService, msg -> {
        });

        int defaultBinaryMetadataContentLength;
        XMLMessageProducer producer = jcsmpSession.getMessageProducer(new SimpleJCSMPEventHandler());
        try {
            for (XMLMessage message : messages) {
                producer.send(message, JCSMPFactory.onlyInstance().createTopic(destination0));
            }
            BytesMessage defaultMessage = JCSMPFactory.onlyInstance().createMessage(BytesMessage.class);
            producer.send(defaultMessage,
                    JCSMPFactory.onlyInstance().createTopic(RandomStringUtils.randomAlphanumeric(100)));
            defaultBinaryMetadataContentLength = defaultMessage.getBinaryMetadataContentLength(0);
        } finally {
            producer.close();
        }

        assertThat(messages)
                .extracting(m -> m.getBinaryMetadataContentLength(0))
                .as("Message has binary metadata content length")
                .allSatisfy(length -> assertThat(length).isGreaterThan(defaultBinaryMetadataContentLength));

        log.info("Validating message size meters");
        retryAssert(() -> {
            assertThat(meterRegistry.find(SolaceMessageMeterBinder.METER_NAME_PAYLOAD_SIZE)
                    .tag(SolaceMessageMeterBinder.TAG_NAME, consumerProperties.getBindingName())
                    .meters())
                    .hasSize(1)
                    .first()
                    .as("Checking meter %s with name %s",
                            SolaceMessageMeterBinder.METER_NAME_PAYLOAD_SIZE, consumerProperties.getBindingName())
                    .satisfies(isValidMessageSizeMeter(consumerProperties.getBindingName(), numMessages,
                            messages.stream()
                                    .map(m -> m.getContentLength() + m.getAttachmentContentLength())
                                    .mapToLong(l -> l)
                                    .sum()));

            assertThat(meterRegistry.find(SolaceMessageMeterBinder.METER_NAME_TOTAL_SIZE)
                    .tag(SolaceMessageMeterBinder.TAG_NAME, consumerProperties.getBindingName())
                    .meters())
                    .hasSize(1)
                    .first()
                    .as("Checking meter %s with name %s",
                            SolaceMessageMeterBinder.METER_NAME_TOTAL_SIZE, consumerProperties.getBindingName())
                    .satisfies(isValidMessageSizeMeter(consumerProperties.getBindingName(), numMessages,
                            messages.stream()
                                    .map(m -> m.getContentLength() + m.getAttachmentContentLength() +
                                            m.getBinaryMetadataContentLength(0))
                                    .mapToLong(l -> l)
                                    .sum()));
        });

        consumerBinding.unbind();
    }

    @Test
    public void aTopicConsumer_withABusyWorker_recordsItsBacklogUnderTheBindingName(@Autowired SimpleMeterRegistry meterRegistry,
                                                                                     JCSMPSession jcsmpSession,
                                                                                     SpringCloudStreamContext context) throws Exception {
        SolaceTestBinder binder = context.getBinder();
        String destination0 = RandomStringUtils.randomAlphanumeric(10);

        ExtendedConsumerProperties<SolaceConsumerProperties> consumerProperties = context.createConsumerProperties();
        consumerProperties.getExtension().setQualityOfService(QualityOfService.AT_MOST_ONCE);
        consumerProperties.setConcurrency(1);
        DirectChannel moduleInputChannel = context.createBindableChannel(
                RandomStringUtils.randomAlphanumeric(100), new BindingProperties());
        Binding<MessageChannel> consumerBinding = binder.bindConsumer(destination0, null, moduleInputChannel, consumerProperties);
        context.binderBindUnbindLatency();
        consumerProperties.populateBindingName(consumerBinding.getBindingName());
        String bindingName = consumerProperties.getBindingName();

        CountDownLatch handlerEntered = new CountDownLatch(1);
        CountDownLatch handlerRelease = new CountDownLatch(1);
        moduleInputChannel.subscribe(message -> {
            handlerEntered.countDown();
            try {
                handlerRelease.await(1, TimeUnit.MINUTES);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });

        XMLMessageProducer producer = jcsmpSession.getMessageProducer(new SimpleJCSMPEventHandler());
        try {
            producer.send(directMessage(), JCSMPFactory.onlyInstance().createTopic(destination0));
            // Send the second message only when the worker holds the first. A sample taken earlier counts both as
            // waiting, and the maximum of the meter keeps that count.
            assertThat(handlerEntered.await(1, TimeUnit.MINUTES)).as("the first message reached the handler").isTrue();
            producer.send(directMessage(), JCSMPFactory.onlyInstance().createTopic(destination0));
        } finally {
            producer.close();
        }

        try {
            retryAssert(() -> {
                assertThat(bindingMeter(meterRegistry, SolaceMessageMeterBinder.METER_NAME_QUEUE_SIZE, bindingName).max())
                        .as("the second message waits while the first one holds the only worker")
                        .isEqualTo(1);
                assertThat(bindingMeter(meterRegistry, SolaceMessageMeterBinder.METER_NAME_ACTIVE_MESSAGES_SIZE, bindingName).max())
                        .isEqualTo(1);
                assertThat(bindingMeter(meterRegistry, SolaceMessageMeterBinder.METER_NAME_QUEUE_BACKPRESSURE, bindingName).count())
                        .isPositive();
            });
        } finally {
            handlerRelease.countDown();
        }
        retryAssert(() -> assertThat(bindingMeter(meterRegistry, SolaceMessageMeterBinder.METER_NAME_QUEUE_WAIT_TIME, bindingName).count())
                .isEqualTo(2));

        consumerBinding.unbind();
    }

    private static BytesMessage directMessage() {
        BytesMessage message = JCSMPFactory.onlyInstance().createMessage(BytesMessage.class);
        message.setDeliveryMode(DeliveryMode.DIRECT);
        return message;
    }

    private static DistributionSummary bindingMeter(SimpleMeterRegistry meterRegistry, String meterName, String bindingName) {
        DistributionSummary meter = meterRegistry.find(meterName)
                .tag(SolaceMessageMeterBinder.TAG_NAME, bindingName)
                .summary();
        assertThat(meter).as("meter %s of binding %s", meterName, bindingName).isNotNull();
        return meter;
    }

    @Test
    public void testProducerMeters(@Autowired SimpleMeterRegistry meterRegistry,
                                   JCSMPSession jcsmpSession,
                                   SpringCloudStreamContext context,
                                   Queue queue,
                                   SempV2Api sempV2Api,
                                   TestInfo testInfo) throws Exception {
        String destination0 = RandomStringUtils.randomAlphanumeric(10);
        sempV2Api.config().createMsgVpnQueueSubscription(new ConfigMsgVpnQueueSubscription().subscriptionTopic(destination0),
                (String) jcsmpSession.getProperty(JCSMPProperties.VPN_NAME),
                queue.getName(),
                null, null);

        SolaceTestBinder binder = context.getBinder();


        ExtendedProducerProperties<SolaceProducerProperties> producerProperties = context
                .createProducerProperties(testInfo);
        producerProperties.setUseNativeEncoding(true);

        BindingProperties bindingProperties = new BindingProperties();
        bindingProperties.setProducer(producerProperties);
        DirectChannel moduleOutputChannel = context.createBindableChannel(
                RandomStringUtils.randomAlphanumeric(100), bindingProperties);
        Binding<MessageChannel> producerBinding = binder.bindProducer(
                destination0, moduleOutputChannel, producerProperties);

        context.binderBindUnbindLatency();
        producerProperties.populateBindingName(producerBinding.getBindingName());

        Message<?> message = MessageGenerator.generateMessage(
                        i -> RandomStringUtils.randomAlphanumeric(100),
                        i -> Map.of(MessageHeaders.CONTENT_TYPE, MimeTypeUtils.TEXT_PLAIN_VALUE))
                .build();
        int numMessages = 1;

        moduleOutputChannel.send(message);

        FlowReceiver flowReceiver = jcsmpSession.createFlow(null,
                new ConsumerFlowProperties().setEndpoint(queue).setStartState(true));
        List<BytesXMLMessage> receivedMessages = new ArrayList<>();
        try {
            log.info("Consuming messages");
            for (int i = 0; i < numMessages; i++) {
                BytesXMLMessage receivedMessage = flowReceiver.receive((int) TimeUnit.MINUTES.toMillis(1));
                assertThat(receivedMessage).as("Didn't receive message within timeout").isNotNull();
                receivedMessages.add(receivedMessage);
            }
        } finally {
            flowReceiver.close();
        }

        assertThat(receivedMessages).hasSize(numMessages);
        int aggregateContentLength = receivedMessages.stream()
                .mapToInt(XMLMessage::getContentLength)
                .sum();
        int aggregateAttachmentContentLength = receivedMessages.stream()
                .mapToInt(XMLMessage::getAttachmentContentLength)
                .sum();
        int aggregateBinaryMetadataContentLength = receivedMessages.stream()
                .mapToInt(m -> m.getBinaryMetadataContentLength(0))
                .sum();
        log.info("Validating message size meters");
        retryAssert(() -> {
            assertThat(meterRegistry.find(SolaceMessageMeterBinder.METER_NAME_PAYLOAD_SIZE)
                    .tag(SolaceMessageMeterBinder.TAG_NAME, producerProperties.getBindingName())
                    .meters())
                    .singleElement()
                    .as("Checking meter %s with name %s",
                            SolaceMessageMeterBinder.METER_NAME_PAYLOAD_SIZE, producerProperties.getBindingName())
                    .satisfies(isValidMessageSizeMeter(producerProperties.getBindingName(), numMessages,
                            aggregateContentLength + aggregateAttachmentContentLength));

            assertThat(meterRegistry.find(SolaceMessageMeterBinder.METER_NAME_TOTAL_SIZE)
                    .tag(SolaceMessageMeterBinder.TAG_NAME, producerProperties.getBindingName())
                    .meters())
                    .singleElement()
                    .as("Checking meter %s with name %s",
                            SolaceMessageMeterBinder.METER_NAME_TOTAL_SIZE, producerProperties.getBindingName())
                    .satisfies(isValidMessageSizeMeter(producerProperties.getBindingName(), numMessages,
                            aggregateContentLength +
                                    aggregateAttachmentContentLength +
                                    aggregateBinaryMetadataContentLength));
        });

        producerBinding.unbind();
    }
}
