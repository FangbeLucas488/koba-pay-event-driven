package ci.architectjuniors.kobapay.transmngt.service;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

import ci.architectjuniors.kobapay.common.event.WalletMovementCommand;
import ci.architectjuniors.kobapay.transmngt.configuration.properties.MessagingProperties;
import ci.architectjuniors.kobapay.transmngt.configuration.RabbitMqConfiguration;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Makes ONE attempt to put a command in the main queue and waits for the broker
 * verdict (publisher confirm).
 * A full queue configured with {@code x-overflow=reject-publish} answers with a
 * nack, which is the signal used
 * by the retry and the dead letter queue.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ConfirmedCommandSender {

    private final RabbitTemplate rabbitTemplate;
    private final MessagingProperties properties;

    /**
     * @return true only when the broker confirmed that the main queue accepted the
     *         command
     */
    public boolean trySend(WalletMovementCommand command) {
        CorrelationData correlation = new CorrelationData(String.valueOf(command.reference()));
        try {
            rabbitTemplate.convertAndSend(
                    RabbitMqConfiguration.EXCHANGE,
                    RabbitMqConfiguration.MOVEMENT_COMMAND_ROUTING_KEY,
                    command,
                    correlation);
            CorrelationData.Confirm confirm = correlation.getFuture()
                    .get(properties.confirmTimeout().toMillis(), TimeUnit.MILLISECONDS);
            if (!confirm.isAck()) {
                log.debug("Command {} nacked by the broker: {}", command.reference(), confirm.reason());
            }
            return confirm.isAck();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        } catch (ExecutionException | TimeoutException | AmqpException failure) {
            log.warn("Command {} not confirmed by the broker: {}", command.reference(), failure.toString());
            return false;
        }
    }
}