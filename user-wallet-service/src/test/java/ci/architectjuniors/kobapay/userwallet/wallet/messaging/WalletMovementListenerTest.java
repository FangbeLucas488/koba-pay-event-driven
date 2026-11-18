package ci.architectjuniors.kobapay.userwallet.wallet.messaging;

import ci.architectjuniors.kobapay.common.event.WalletMovementCommand;
import ci.architectjuniors.kobapay.common.event.WalletMovementDirection;
import ci.architectjuniors.kobapay.common.event.WalletMovementResult;
import ci.architectjuniors.kobapay.userwallet.configuration.RabbitMqConfiguration;
import ci.architectjuniors.kobapay.userwallet.model.dto.wallet.WalletResponse;
import ci.architectjuniors.kobapay.userwallet.service.wallet.WalletService;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.math.BigDecimal;
import java.util.UUID;

import static org.mockito.Mockito.*;

class WalletMovementListenerTest {

    private final WalletService walletService = mock(WalletService.class);
    private final RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
    private final WalletMovementListener listener = new WalletMovementListener(walletService, rabbitTemplate);

    @Test
    void consumesDebitCommandAndPublishesUpdatedBalance() {
        UUID reference = UUID.randomUUID();
        WalletMovementCommand command = new WalletMovementCommand(
                reference, 7L, WalletMovementDirection.DEBIT, new BigDecimal("1250"));
        WalletResponse response = mock(WalletResponse.class);
        when(response.balance()).thenReturn(new BigDecimal("8750"));
        when(walletService.debit(7L, command.amount(), reference)).thenReturn(response);

        listener.handle(command);

        verify(walletService).debit(7L, command.amount(), reference);
        verify(rabbitTemplate).convertAndSend(
                RabbitMqConfiguration.EXCHANGE,
                RabbitMqConfiguration.MOVEMENT_RESULT_ROUTING_KEY,
                WalletMovementResult.succeeded(reference, new BigDecimal("8750")));
    }
}
