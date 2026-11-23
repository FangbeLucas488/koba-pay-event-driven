package ci.architectjuniors.kobapay.userwallet.wallet.messaging;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

import ci.architectjuniors.kobapay.common.event.WalletMovementResult;
import ci.architectjuniors.kobapay.userwallet.configuration.RabbitMqConfiguration;
import ci.architectjuniors.kobapay.userwallet.configuration.properties.MessagingProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Makes ONE attempt to put a result in the result queue and waits for the
 * broker verdict (publisher confirm).
 * A full queue configured with {@code x-overflow=reject-publish} answers with a
 * nack, which is the signal used
 * by the retry and the dead letter queue.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ConfirmedResultSender {

    private final RabbitTemplate rabbitTemplate;
    private final MessagingProperties properties;

    /**
     * @return true only when the broker confirmed that the result queue accepted
     *         the result
     */
    public boolean trySend(WalletMovementResult result) {
        CorrelationData correlation = new CorrelationData(String.valueOf(result.reference()));
        try {
            rabbitTemplate.convertAndSend(
                    RabbitMqConfiguration.EXCHANGE,
                    RabbitMqConfiguration.MOVEMENT_RESULT_ROUTING_KEY,
                    result,
                    correlation);
            CorrelationData.Confirm confirm = correlation.getFuture()
                    .get(properties.confirmTimeout().toMillis(), TimeUnit.MILLISECONDS);
            if (!confirm.isAck()) {
                log.debug("Result {} nacked by the broker: {}", result.reference(), confirm.reason());
            }
            return confirm.isAck();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        } catch (ExecutionException | TimeoutException | AmqpException failure) {
            log.warn("Result {} not confirmed by the broker: {}", result.reference(), failure.toString());
            return false;
        }
    }
}