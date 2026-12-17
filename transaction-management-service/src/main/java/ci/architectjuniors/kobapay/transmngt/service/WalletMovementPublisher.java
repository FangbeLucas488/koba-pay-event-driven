package ci.architectjuniors.kobapay.transmngt.service;

import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.stereotype.Component;

import ci.architectjuniors.kobapay.common.event.WalletMovementCommand;
import ci.architectjuniors.kobapay.common.event.WalletMovementDirection;
import ci.architectjuniors.kobapay.common.exception.MessagingUnavailableException;
import ci.architectjuniors.kobapay.common.messaging.BearerTokenPostProcessor;
import ci.architectjuniors.kobapay.common.messaging.RoutePublisher;
import ci.architectjuniors.kobapay.common.security.ServiceTokenProvider;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionEntity;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Publishes the wallet movement commands. The JWT granted to this service by Keycloak travels in the
 * {@code Authorization} header of the message (its refresh token travels in {@code X-Refresh-Token}), never in
 * the command itself. The user at the origin of the flow travels in {@code X-User-Id}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WalletMovementPublisher {

    private final RoutePublisher routePublisher;
    private final ServiceTokenProvider serviceTokenProvider;

    public void publish(TransactionEntity transaction) {
        WalletMovementDirection direction = switch (transaction.getType()) {
            case DEPOSIT -> WalletMovementDirection.CREDIT;
            case WITHDRAWAL -> WalletMovementDirection.DEBIT;
        };
        send(transaction, direction);
    }

    public void publishTransferResolution(TransactionEntity transaction) {
        send(transaction, WalletMovementDirection.RESOLVE);
    }

    private void send(TransactionEntity transaction, WalletMovementDirection direction) {
        WalletMovementCommand command = new WalletMovementCommand(
                transaction.getReference(),
                transaction.getWalletId(),
                transaction.getUserId(),
                direction,
                transaction.getAmount(),
                transferRecipientPhone(transaction, direction));
        try {
            // One new access + refresh token pair per message: a refresh token can be used only once.
            // Published to the command queue only: if it cannot keep the message, RabbitMQ dead-letters it
            // The logged-in user is added to the X-User-Id header by RoutePublisher, from the SecurityContextHolder
            routePublisher.publish(command, new BearerTokenPostProcessor(serviceTokenProvider.newMessageTokens()));
        } catch (OAuth2AuthorizationException | IllegalStateException unavailable) {
            // Keycloak (service token) is down: the command was NOT sent. A broker failure is already a
            // MessagingUnavailableException (RoutePublisher).
            throw new MessagingUnavailableException(
                    "Command " + command.reference() + " could not be published", unavailable);
        }
        log.debug("Command {} published ({})", command.reference(), direction);
    }

    private static String transferRecipientPhone(TransactionEntity transaction, WalletMovementDirection direction) {
        if (direction != WalletMovementDirection.RESOLVE
                || transaction.getType() != TransactionType.WITHDRAWAL
                || transaction.getTransferReference() == null
                || transaction.getReversalOfTransferReference() != null) {
            return null;
        }
        return transaction.getCounterpartyPhoneNumber();
    }
}
