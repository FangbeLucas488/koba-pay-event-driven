package ci.architectjuniors.kobapay.userwallet.wallet.messaging;

import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

import ci.architectjuniors.kobapay.common.event.WalletMovementCommand;
import ci.architectjuniors.kobapay.common.event.WalletMovementDirection;
import ci.architectjuniors.kobapay.common.event.WalletMovementResult;
import ci.architectjuniors.kobapay.common.event.WalletSnapshot;
import ci.architectjuniors.kobapay.common.exception.BusinessRuleException;
import ci.architectjuniors.kobapay.common.exception.InsufficientBalanceException;
import ci.architectjuniors.kobapay.common.exception.ResourceNotFoundException;
import ci.architectjuniors.kobapay.userwallet.configuration.RabbitMqConfiguration;
import ci.architectjuniors.kobapay.userwallet.model.dto.wallet.WalletResponse;
import ci.architectjuniors.kobapay.userwallet.service.wallet.WalletService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Component
@RequiredArgsConstructor
public class WalletMovementListener {

    private final WalletService walletService;
    private final RabbitTemplate rabbitTemplate;

    @RabbitListener(queues = RabbitMqConfiguration.MOVEMENT_COMMAND_QUEUE)
    public void handle(WalletMovementCommand command) {
        WalletMovementResult result;
        WalletResponse wallet = null;
        WalletResponse counterparty = null;
        try {
            wallet = command.walletId() == null
                    ? walletService.getByUserId(command.userId())
                    : walletService.getById(command.walletId());
            if (command.direction() == WalletMovementDirection.RESOLVE
                    && command.counterpartyPhoneNumber() == null) {
                throw new BusinessRuleException("Le numéro du destinataire est obligatoire");
            }
            if (command.counterpartyPhoneNumber() != null) {
                counterparty = walletService.getByPhoneNumber(command.counterpartyPhoneNumber());
                if (wallet.userId().equals(counterparty.userId())) {
                    throw new BusinessRuleException("Vous ne pouvez pas vous envoyer de l'argent à vous-même");
                }
            }

            if (command.direction() == WalletMovementDirection.RESOLVE) {
                result = WalletMovementResult.resolved(command.reference(),
                        snapshot(wallet), snapshot(counterparty));
            } else {
                WalletResponse updatedWallet = switch (command.direction()) {
                    case CREDIT -> walletService.credit(wallet.id(), command.amount(), command.reference());
                    case DEBIT -> walletService.debit(wallet.id(), command.amount(), command.reference());
                    case RESOLVE -> throw new IllegalStateException("Resolution should not apply a movement");
                };
                result = WalletMovementResult.succeeded(command.reference(), updatedWallet.balance(),
                        snapshot(updatedWallet), snapshot(counterparty));
            }
        } catch (InsufficientBalanceException failure) {
            result = WalletMovementResult.failed(command.reference(), "INSUFFICIENT_BALANCE", failure.getMessage(),
                    snapshot(wallet), snapshot(counterparty));
        } catch (ResourceNotFoundException failure) {
            result = WalletMovementResult.failed(command.reference(), "WALLET_NOT_FOUND", failure.getMessage(),
                    snapshot(wallet), snapshot(counterparty));
        } catch (BusinessRuleException failure) {
            result = WalletMovementResult.failed(command.reference(), "BUSINESS_RULE", failure.getMessage(),
                    snapshot(wallet), snapshot(counterparty));
        }

        log.info("Mouvement {} traité pour le portefeuille {} : {}", command.reference(),
                command.walletId(), result.succeeded() ? "SUCCESS" : result.failureCode());
        rabbitTemplate.convertAndSend(
                RabbitMqConfiguration.EXCHANGE,
                RabbitMqConfiguration.MOVEMENT_RESULT_ROUTING_KEY,
                result,
                message -> {
                    message.getMessageProperties().setDeliveryMode(MessageDeliveryMode.PERSISTENT);
                    return message;
                });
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
