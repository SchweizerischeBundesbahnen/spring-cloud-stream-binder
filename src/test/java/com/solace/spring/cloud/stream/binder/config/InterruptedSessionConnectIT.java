package com.solace.spring.cloud.stream.binder.config;

import com.solace.spring.cloud.stream.binder.config.autoconfigure.JCSMPSessionConfiguration;
import com.solace.spring.cloud.stream.binder.health.contributors.SolaceBinderHealthContributor;
import com.solacesystems.jcsmp.JCSMPInterruptedException;
import com.solacesystems.jcsmp.JCSMPProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.springframework.boot.health.contributor.Health;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.awaitility.Awaitility.await;

/**
 * An application that is stopped while it is still starting interrupts the thread that connects its JCSMP session.
 * JCSMP reports this interrupt as an error of its own. If the binder does not say that connecting was aborted, the
 * operator looks for a broker or network problem that does not exist.
 * <p>
 * The test uses no real broker. A local socket accepts the connection and never answers, so the binder waits for the
 * login response when the test interrupts it. If the binder waits for the TCP handshake instead, JCSMP throws a
 * different exception. That case has no test: no address keeps a TCP handshake waiting on every operating system the
 * build runs on.
 */
@Execution(ExecutionMode.SAME_THREAD)
public class InterruptedSessionConnectIT {
    private static final Duration THE_LOGIN_REACHES_THE_BROKER_WITHIN = Duration.ofSeconds(10);
    private static final Duration THE_THREAD_WAITS_FOR_THE_LOGIN_RESPONSE_WITHIN = Duration.ofSeconds(10);
    private static final Duration AN_INTERRUPTED_CONNECTION_ATTEMPT_ENDS_WITHIN = Duration.ofSeconds(10);
    private static final String ABORTED_CONNECTION_MESSAGE = "Connecting the JCSMP session to %s was aborted because " +
            "the connecting thread was interrupted. This happens when the application is stopped while it starts, " +
            "and it is not a broker or network error.";

    private final JCSMPSessionConfiguration sessionConfiguration = new JCSMPSessionConfiguration();
    private final SolaceBinderHealthContributor binderHealth = new SolaceHealthIndicatorsConfiguration().solaceBinderHealthContributor();
    private ServerSocket brokerThatNeverAnswers;
    private volatile Socket binderConnectionAtTheBroker;

    @BeforeEach
    void openABrokerThatNeverAnswers() throws IOException {
        brokerThatNeverAnswers = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
    }

    @AfterEach
    void closeTheContextAndTheBroker() throws IOException {
        sessionConfiguration.destroy();
        brokerThatNeverAnswers.close();
        if (binderConnectionAtTheBroker != null) {
            binderConnectionAtTheBroker.close();
        }
    }

    @Test
    void connectingTheSession_interruptedWhileWaitingForTheLoginResponse_throwsAnErrorThatSaysItWasAborted() {
        InterruptedConnectionAttempt attempt = interruptConnectingWhileWaitingForTheLoginResponse();

        assertThat(attempt.failure()).hasMessage(ABORTED_CONNECTION_MESSAGE, hostOfTheBroker());
    }

    @Test
    void connectingTheSession_interruptedWhileWaitingForTheLoginResponse_keepsTheJcsmpErrorAsTheCause() {
        InterruptedConnectionAttempt attempt = interruptConnectingWhileWaitingForTheLoginResponse();

        assertThat(attempt.failure()).hasCauseInstanceOf(JCSMPInterruptedException.class);
    }

    @Test
    void connectingTheSession_interruptedWhileWaitingForTheLoginResponse_leavesTheConnectingThreadInterrupted() {
        InterruptedConnectionAttempt attempt = interruptConnectingWhileWaitingForTheLoginResponse();

        assertThat(attempt.threadStillInterrupted())
                .as("the connecting thread must keep its interrupt flag")
                .isTrue();
    }

    @Test
    void connectingTheSession_interruptedWhileWaitingForTheLoginResponse_showsTheAbortInTheSessionHealth() {
        interruptConnectingWhileWaitingForTheLoginResponse();

        Health sessionHealth = binderHealth.getSolaceSessionHealthIndicator().health();
        assertThat(sessionHealth.getDetails()).containsEntry("error",
                IllegalStateException.class.getName() + ": " + ABORTED_CONNECTION_MESSAGE.formatted(hostOfTheBroker()));
    }

    private InterruptedConnectionAttempt interruptConnectingWhileWaitingForTheLoginResponse() {
        CompletableFuture<Void> loginReceived = CompletableFuture.runAsync(this::acceptTheLoginAndNeverAnswer);
        CompletableFuture<InterruptedConnectionAttempt> attempt = new CompletableFuture<>();
        Thread connectingThread = new Thread(() -> {
            Throwable failure = catchThrowable(() -> sessionConfiguration.jcsmpSession(propertiesOfTheBroker(),
                    Optional.of(binderHealth), Optional.empty(), Optional.empty()));
            attempt.complete(new InterruptedConnectionAttempt(failure, Thread.currentThread().isInterrupted()));
        }, "connecting-thread");
        connectingThread.setDaemon(true);
        connectingThread.start();

        await().atMost(THE_LOGIN_REACHES_THE_BROKER_WITHIN).until(loginReceived::isDone);
        loginReceived.join();
        await().atMost(THE_THREAD_WAITS_FOR_THE_LOGIN_RESPONSE_WITHIN).until(() -> waitsForTheLoginResponse(connectingThread));
        connectingThread.interrupt();

        await().atMost(AN_INTERRUPTED_CONNECTION_ATTEMPT_ENDS_WITHIN).until(attempt::isDone);
        return attempt.join();
    }

    private void acceptTheLoginAndNeverAnswer() {
        try {
            binderConnectionAtTheBroker = brokerThatNeverAnswers.accept();
            binderConnectionAtTheBroker.getInputStream().read();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static boolean waitsForTheLoginResponse(Thread connectingThread) {
        return connectingThread.getState() == Thread.State.TIMED_WAITING;
    }

    private JCSMPProperties propertiesOfTheBroker() {
        JCSMPProperties properties = new JCSMPProperties();
        properties.setProperty(JCSMPProperties.HOST, hostOfTheBroker());
        properties.setProperty(JCSMPProperties.VPN_NAME, "default");
        properties.setProperty(JCSMPProperties.USERNAME, "default");
        return properties;
    }

    private String hostOfTheBroker() {
        return "tcp://" + brokerThatNeverAnswers.getInetAddress().getHostAddress() + ":" + brokerThatNeverAnswers.getLocalPort();
    }

    /**
     * The result of a connection attempt whose thread was interrupted: the exception that reached the caller, and
     * whether the thread still has its interrupt flag.
     */
    private record InterruptedConnectionAttempt(Throwable failure, boolean threadStillInterrupted) {
    }
}
