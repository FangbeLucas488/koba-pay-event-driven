package ci.architectjuniors.kobapay.userwallet.wallet.messaging;

import org.springframework.stereotype.Component;

import ci.architectjuniors.kobapay.common.event.WalletMovementResult;
import ci.architectjuniors.kobapay.common.messaging.BearerTokenPostProcessor;
import ci.architectjuniors.kobapay.common.messaging.RoutePublisher;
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

    private final RoutePublisher routePublisher;
    private final ServiceTokenProvider serviceTokenProvider;

    public void publish(WalletMovementResult result) {
        // One new access + refresh token pair per message: a refresh token can be used only once.
        // 5 confirmed attempts on the result queue, then the dead letter queue (see RoutePublisher)
        routePublisher.publish(result, new BearerTokenPostProcessor(serviceTokenProvider.newMessageTokens()));
        log.debug("Result {} published", result.reference());
    }
}
