package ci.architectjuniors.kobapay.userwallet.wallet.messaging;

import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

import ci.architectjuniors.kobapay.common.event.WalletMovementResult;
import ci.architectjuniors.kobapay.common.messaging.BearerTokenPostProcessor;
import ci.architectjuniors.kobapay.common.messaging.MessagingTopology;
import ci.architectjuniors.kobapay.common.security.ServiceTokenProvider;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Sends a movement result to transaction-management-service. The JWT granted to this service by Keycloak travels in
 * the {@code Authorization} header of the message, never in the result itself.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WalletMovementResultPublisher {

    private final RabbitTemplate rabbitTemplate;
    private final ServiceTokenProvider serviceTokenProvider;

    public void publish(WalletMovementResult result) {
        rabbitTemplate.convertAndSend(
                MessagingTopology.EVENTS_EXCHANGE,
                MessagingTopology.MOVEMENT_RESULT_ROUTING_KEY,
                result,
                new BearerTokenPostProcessor(serviceTokenProvider.serviceToken()));
        log.debug("Result {} published", result.reference());
    }
}
