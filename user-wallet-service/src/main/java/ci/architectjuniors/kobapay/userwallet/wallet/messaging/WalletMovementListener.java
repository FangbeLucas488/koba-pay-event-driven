package ci.architectjuniors.kobapay.userwallet.wallet.messaging;

import ci.architectjuniors.kobapay.common.event.WalletMovementCommand;
import ci.architectjuniors.kobapay.common.event.WalletMovementDirection;
import ci.architectjuniors.kobapay.common.event.WalletMovementResult;
import ci.architectjuniors.kobapay.common.exception.BusinessRuleException;
import ci.architectjuniors.kobapay.common.exception.InsufficientBalanceException;
import ci.architectjuniors.kobapay.common.exception.ResourceNotFoundException;
import ci.architectjuniors.kobapay.userwallet.configuration.RabbitMqConfiguration;
import ci.architectjuniors.kobapay.userwallet.model.dto.wallet.WalletResponse;
import ci.architectjuniors.kobapay.userwallet.service.wallet.WalletService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class WalletMovementListener {

    private final WalletService walletService;
    private final RabbitTemplate rabbitTemplate;

    @RabbitListener(queues = RabbitMqConfiguration.MOVEMENT_COMMAND_QUEUE)
    public void handle(WalletMovementCommand command) {
        WalletMovementResult result;
        try {
            WalletResponse wallet = switch (command.direction()) {
                case CREDIT -> walletService.credit(command.walletId(), command.amount(), command.reference());
                case DEBIT -> walletService.debit(command.walletId(), command.amount(), command.reference());
            };
            result = WalletMovementResult.succeeded(command.reference(), wallet.balance());
        } catch (InsufficientBalanceException failure) {
            result = WalletMovementResult.failed(command.reference(), "INSUFFICIENT_BALANCE", failure.getMessage());
        } catch (ResourceNotFoundException failure) {
            result = WalletMovementResult.failed(command.reference(), "WALLET_NOT_FOUND", failure.getMessage());
        } catch (BusinessRuleException failure) {
            result = WalletMovementResult.failed(command.reference(), "BUSINESS_RULE", failure.getMessage());
        }

        log.info("Mouvement {} traité pour le portefeuille {} : {}", command.reference(),
                command.walletId(), result.succeeded() ? "SUCCESS" : result.failureCode());
        rabbitTemplate.convertAndSend(
                RabbitMqConfiguration.EXCHANGE,
                RabbitMqConfiguration.MOVEMENT_RESULT_ROUTING_KEY,
                result);
    }
}
