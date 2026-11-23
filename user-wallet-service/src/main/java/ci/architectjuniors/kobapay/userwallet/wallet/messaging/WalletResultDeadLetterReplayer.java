package ci.architectjuniors.kobapay.userwallet.wallet.messaging;

import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import ci.architectjuniors.kobapay.common.event.WalletMovementResult;
import ci.architectjuniors.kobapay.userwallet.configuration.RabbitMqConfiguration;
import ci.architectjuniors.kobapay.userwallet.service.keycloak.MessagingTokenClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Puts the parked results back in the result queue as soon as it accepts
 * messages again (the consumer has drained it).
 * Each parked result is retried once per cycle: if the result queue still
 * refuses it, it goes back to the dead letter
 * queue and the cycle stops until the next run.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WalletResultDeadLetterReplayer {

    private final RabbitTemplate rabbitTemplate;
    private final ConfirmedResultSender resultSender;
    private final MessagingTokenClient messagingTokenClient;

    @Scheduled(fixedDelayString = "${koba-pay.messaging.replay-interval:PT5S}")
    public void replay() {
        WalletMovementResult parked;
        while ((parked = receiveParkedResult()) != null) {
            // A fresh token: the one the result had when it was published is long gone
            WalletMovementResult signed = parked.withServiceToken(messagingTokenClient.serviceToken());
            if (!resultSender.trySend(signed)) {
                parkAgain(parked);
                return;
            }
            log.info("Result {} replayed from the dead letter queue", parked.reference());
        }
    }

    private WalletMovementResult receiveParkedResult() {
        return rabbitTemplate.receiveAndConvert(
                RabbitMqConfiguration.MOVEMENT_RESULT_DEAD_LETTER_QUEUE,
                new ParameterizedTypeReference<WalletMovementResult>() {
                });
    }

    private void parkAgain(WalletMovementResult result) {
        try {
            rabbitTemplate.convertAndSend(RabbitMqConfiguration.MOVEMENT_RESULT_DEAD_LETTER_QUEUE, result);
            log.debug("Result queue still full: result {} stays in the dead letter queue", result.reference());
        } catch (RuntimeException failure) {
            // The movement is already applied: the reference allows a manual recovery of
            // the result
            log.error("Result {} could not be put back in the dead letter queue: {}", result, failure.toString());
        }
    }
}