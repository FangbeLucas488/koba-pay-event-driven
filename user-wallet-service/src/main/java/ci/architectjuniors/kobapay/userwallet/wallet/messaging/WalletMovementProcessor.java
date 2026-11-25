package ci.architectjuniors.kobapay.userwallet.wallet.messaging;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Component;

import ci.architectjuniors.kobapay.common.event.WalletMovementCommand;
import ci.architectjuniors.kobapay.common.event.WalletMovementDirection;
import ci.architectjuniors.kobapay.common.event.WalletMovementResult;
import ci.architectjuniors.kobapay.common.event.WalletSnapshot;
import ci.architectjuniors.kobapay.common.exception.BusinessRuleException;
import ci.architectjuniors.kobapay.common.exception.InsufficientBalanceException;
import ci.architectjuniors.kobapay.common.exception.ResourceNotFoundException;
import ci.architectjuniors.kobapay.userwallet.model.dto.wallet.WalletResponse;
import ci.architectjuniors.kobapay.userwallet.service.wallet.WalletService;
import lombok.RequiredArgsConstructor;

/**
 * Applies a wallet movement command. The scopes are checked by
 * {@code @PreAuthorize} against the
 * {@code SecurityContext} that {@link WalletMovementListener} fills from the
 * validated JWT of the {@code Authorization} header.
 *
 * <p>
 * Scopes required from the sender (granted by Keycloak to the
 * transaction-management-service client):
 * {@code command:publish} (right to send commands) plus {@code wallet:credit}
 * or {@code wallet:debit}
 * (right to move money in that direction).
 *
 * <p>
 * This must stay a separate bean: {@code @PreAuthorize} works through a proxy,
 * so a call from the listener
 * class to its own methods would not be checked.
 */
@Component
@RequiredArgsConstructor
public class WalletMovementProcessor {

    private final WalletService walletService;

    @PreAuthorize("hasAuthority('SCOPE_command:publish') and hasAuthority('SCOPE_wallet:credit')")
    public WalletMovementResult credit(WalletMovementCommand command) {
        return process(command);
    }

    @PreAuthorize("hasAuthority('SCOPE_command:publish') and hasAuthority('SCOPE_wallet:debit')")
    public WalletMovementResult debit(WalletMovementCommand command) {
        return process(command);
    }

    @PreAuthorize("hasAuthority('SCOPE_command:publish') and hasAuthority('SCOPE_wallet:credit')")
    public WalletMovementResult resolve(WalletMovementCommand command) {
        return process(command);
    }

    private WalletMovementResult process(WalletMovementCommand command) {
        WalletResponse wallet = null;
        WalletResponse counterparty = null;
        try {
            // The user id comes from the command body: the service token carries no user id
            // and does not
            // sign the body, so the sender is trusted (authenticated by the listener), not
            // the payload itself.
            wallet = command.walletId() == null
                    ? walletService.getByUserId(command.userId())
                    : walletService.getById(command.walletId());

            if (command.direction() == WalletMovementDirection.RESOLVE
                    && command.counterpartyPhoneNumber() == null) {
                throw new BusinessRuleException("The counterparty phone number is required");
            }
            if (command.counterpartyPhoneNumber() != null) {
                counterparty = walletService.getByPhoneNumber(command.counterpartyPhoneNumber());
                if (wallet.userId().equals(counterparty.userId())) {
                    throw new BusinessRuleException("You cannot send money to yourself");
                }
            }

            if (command.direction() == WalletMovementDirection.RESOLVE) {
                return WalletMovementResult.resolved(command.reference(),
                        snapshot(wallet), snapshot(counterparty));
            }

            WalletResponse updatedWallet = command.direction() == WalletMovementDirection.CREDIT
                    ? walletService.credit(wallet.id(), command.amount(), command.reference())
                    : walletService.debit(wallet.id(), command.amount(), command.reference());
            return WalletMovementResult.succeeded(command.reference(), updatedWallet.balance(),
                    snapshot(updatedWallet), snapshot(counterparty));

        } catch (InsufficientBalanceException failure) {
            return failed(command, "INSUFFICIENT_BALANCE", failure, wallet, counterparty);
        } catch (ResourceNotFoundException failure) {
            return failed(command, "WALLET_NOT_FOUND", failure, wallet, counterparty);
        } catch (BusinessRuleException failure) {
            return failed(command, "BUSINESS_RULE", failure, wallet, counterparty);
        }
    }

    private static WalletMovementResult failed(WalletMovementCommand command, String code, RuntimeException failure,
            WalletResponse wallet, WalletResponse counterparty) {
        return WalletMovementResult.failed(command.reference(), code, failure.getMessage(),
                snapshot(wallet), snapshot(counterparty));
    }

    private static WalletSnapshot snapshot(WalletResponse wallet) {
        if (wallet == null) {
            return null;
        }
        return new WalletSnapshot(
                wallet.id(),
                wallet.userId(),
                wallet.ownerFirstName(),
                wallet.ownerLastName(),
                wallet.ownerPhoneNumber());
    }
}
