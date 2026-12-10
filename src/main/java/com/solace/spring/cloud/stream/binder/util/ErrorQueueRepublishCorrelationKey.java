package com.solace.spring.cloud.stream.binder.util;

import com.solacesystems.jcsmp.BytesXMLMessage;
import com.solacesystems.jcsmp.JCSMPException;
import com.solacesystems.jcsmp.XMLMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import static com.solace.spring.cloud.stream.binder.util.XMLMessageIds.messageIdOf;

/**
 * Carries a failed message through its republish to the error queue: retries a copy that cannot be sent or that the
 * broker refuses, accepts the failed message once the broker has taken the copy, and settles it as failed when every
 * attempt is used up.
 */
@Slf4j
@RequiredArgsConstructor
public class ErrorQueueRepublishCorrelationKey {
    private final ErrorQueueInfrastructure errorQueueInfrastructure;
    private final BytesXMLMessage message;
    private long errorQueueDeliveryAttempt = 0;


    public void handleSuccess() {
        message.ackMessage();
    }

    public void handleError() {
        while (true) {
            if (errorQueueDeliveryAttempt >= errorQueueInfrastructure.getMaxDeliveryAttempts()) {
                fallback();
                break;
            } else {
                errorQueueDeliveryAttempt++;
                log.info("Republishing XMLMessage {} to error queue {} - attempt {} of {}",
                        getSourceMessageId(), errorQueueInfrastructure.getErrorQueueName(),
                        errorQueueDeliveryAttempt, errorQueueInfrastructure.getMaxDeliveryAttempts());
                try {
                    errorQueueInfrastructure.send(message, this);
                    break;
                } catch (Exception e) {
                    log.warn("Could not send XMLMessage {} to error queue {}",
                            getSourceMessageId(), errorQueueInfrastructure.getErrorQueueName(), e);
                }
            }
        }
    }

    private void fallback() {
        log.error("Could not republish XMLMessage {} to error queue {} in {} attempts. The message is lost if the " +
                        "binding has already accepted it, and redelivered otherwise",
                getSourceMessageId(), errorQueueInfrastructure.getErrorQueueName(),
                errorQueueInfrastructure.getMaxDeliveryAttempts());
        settleAsFailed();
    }

    private void settleAsFailed() {
        try {
            message.settle(XMLMessage.Outcome.FAILED);
        } catch (JCSMPException ex) {
            log.error("Could not settle XMLMessage {} as failed", getSourceMessageId(), ex);
        }
    }

    public String getSourceMessageId() {
        return messageIdOf(message);
    }

    public String getErrorQueueName() {
        return errorQueueInfrastructure.getErrorQueueName();
    }

    long getErrorQueueDeliveryAttempt() {
        return errorQueueDeliveryAttempt;
    }
}
