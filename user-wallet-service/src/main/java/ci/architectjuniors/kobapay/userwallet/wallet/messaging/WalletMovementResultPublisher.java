package ci.architectjuniors.kobapay.userwallet.wallet.messaging;

import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

import ci.architectjuniors.kobapay.common.event.WalletMovementResult;
import ci.architectjuniors.kobapay.userwallet.configuration.RabbitMqConfiguration;
import ci.architectjuniors.kobapay.userwallet.configuration.properties.MessagingProperties;
import ci.architectjuniors.kobapay.userwallet.service.keycloak.MessagingTokenClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Sends a movement result to transaction-management-service: retries while the
 * result queue is full, then parks it.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WalletMovementResultPublisher {

    private final RabbitTemplate rabbitTemplate;
    private final MessagingTokenClient messagingTokenClient;
    private final ConfirmedResultSender resultSender;
    private final MessagingProperties properties;

    public void publish(WalletMovementResult result) {
        if (!publishWithRetry(result)) {
            parkInDeadLetterQueue(result);
        }
    }

    /**
     * Tries up to {@code maxAttempts} times to get the result accepted by the
     * result queue.
     */
    private boolean publishWithRetry(WalletMovementResult result) {
        WalletMovementResult signed = result.withServiceToken(messagingTokenClient.serviceToken());
        for (int attempt = 1; attempt <= properties.maxAttempts(); attempt++) {
            if (resultSender.trySend(signed)) {
                return true;
            }
            log.warn("Result {} refused by the result queue (attempt {}/{})",
                    result.reference(), attempt, properties.maxAttempts());
            if (attempt < properties.maxAttempts() && !pauseBeforeNextAttempt()) {
                return false;
            }
        }
        return false;
    }

    private boolean pauseBeforeNextAttempt() {
        try {
            Thread.sleep(properties.retryDelay().toMillis());
            return true;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * The result queue stayed saturated: the result waits in the dead letter queue
     * until
     * {@link WalletResultDeadLetterReplayer} can put it back. It is parked WITHOUT
     * its service token (a fresh one is
     * issued at replay time, the old one would be expired by then).
     */
    private void parkInDeadLetterQueue(WalletMovementResult result) {
        rabbitTemplate.convertAndSend(RabbitMqConfiguration.MOVEMENT_RESULT_DEAD_LETTER_QUEUE, result);
        log.error("Result {} moved to the dead letter queue after {} refused attempts",
                result.reference(), properties.maxAttempts());
    }
}