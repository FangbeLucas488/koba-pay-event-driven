package ci.architectjuniors.kobapay.transmngt.service;

import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import ci.architectjuniors.kobapay.common.event.WalletMovementCommand;
import ci.architectjuniors.kobapay.transmngt.configuration.RabbitMqConfiguration;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Puts the parked commands back in the main queue as soon as it accepts
 * messages again (the consumer has drained it).
 * Each parked command is retried once per cycle: if the main queue still
 * refuses it, it goes back to the dead letter
 * queue and the cycle stops until the next run.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WalletCommandDeadLetterReplayer {

    private final RabbitTemplate rabbitTemplate;
    private final ConfirmedCommandSender commandSender;
    private final ServiceTokenClient serviceTokenClient;

    @Scheduled(fixedDelayString = "${koba-pay.messaging.replay-interval:PT5S}")
    public void replay() {
        WalletMovementCommand parked;
        while ((parked = receiveParkedCommand()) != null) {
            // A fresh token: the one the command had when it was published is long gone
            WalletMovementCommand signed = parked.withServiceToken(serviceTokenClient.serviceToken());
            if (!commandSender.trySend(signed)) {
                parkAgain(parked);
                return;
            }
            log.info("Command {} replayed from the dead letter queue", parked.reference());
        }
    }

    private WalletMovementCommand receiveParkedCommand() {
        return rabbitTemplate.receiveAndConvert(
                RabbitMqConfiguration.MOVEMENT_COMMAND_DEAD_LETTER_QUEUE,
                new ParameterizedTypeReference<WalletMovementCommand>() {
                });
    }

    private void parkAgain(WalletMovementCommand command) {
        try {
            rabbitTemplate.convertAndSend(RabbitMqConfiguration.MOVEMENT_COMMAND_DEAD_LETTER_QUEUE, command);
            log.debug("Main queue still full: command {} stays in the dead letter queue", command.reference());
        } catch (RuntimeException failure) {
            // The transaction is still PENDING in the database: its reference allows a
            // manual recovery
            log.error("Command {} could not be put back in the dead letter queue: {}", command, failure.toString());
        }
    }
}