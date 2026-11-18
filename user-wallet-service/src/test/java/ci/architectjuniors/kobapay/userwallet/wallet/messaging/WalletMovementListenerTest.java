package ci.architectjuniors.kobapay.userwallet.wallet.messaging;

import ci.architectjuniors.kobapay.common.event.WalletMovementCommand;
import ci.architectjuniors.kobapay.common.event.WalletMovementDirection;
import ci.architectjuniors.kobapay.common.event.WalletMovementResult;
import ci.architectjuniors.kobapay.common.event.WalletSnapshot;
import ci.architectjuniors.kobapay.common.exception.ResourceNotFoundException;
import ci.architectjuniors.kobapay.userwallet.configuration.RabbitMqConfiguration;
import ci.architectjuniors.kobapay.userwallet.model.dto.wallet.WalletResponse;
import ci.architectjuniors.kobapay.userwallet.service.wallet.WalletService;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.mockito.InOrder;

import java.math.BigDecimal;
import java.util.UUID;

import static org.mockito.InOrder.inOrder;
import static org.mockito.Mockito.*;

class WalletMovementListenerTest {

    private final WalletService walletService = mock(WalletService.class);
    private final RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
    private final WalletMovementListener listener = new WalletMovementListener(walletService, rabbitTemplate);

    @Test
    void consumesDebitCommandAndPublishesUpdatedBalance() {
        UUID reference = UUID.randomUUID();
        WalletMovementCommand command = new WalletMovementCommand(
                reference, null, 70L, WalletMovementDirection.DEBIT, new BigDecimal("1250"), null);
        WalletResponse wallet = wallet(7L, 70L, "Awa", "Kouassi", "+2250701020304", "8750");
        when(walletService.getByUserId(70L)).thenReturn(wallet);
        when(walletService.debit(7L, command.amount(), reference)).thenReturn(wallet);

        listener.handle(command);

        verify(walletService).debit(7L, command.amount(), reference);
        verify(rabbitTemplate).convertAndSend(
                RabbitMqConfiguration.EXCHANGE,
                RabbitMqConfiguration.MOVEMENT_RESULT_ROUTING_KEY,
                WalletMovementResult.succeeded(reference, new BigDecimal("8750"),
                        snapshot(wallet), null),
                any(MessagePostProcessor.class));
    }

    @Test
    void resolvesTransferWalletsWithoutApplyingTheDebit() {
        UUID reference = UUID.randomUUID();
        WalletMovementCommand command = new WalletMovementCommand(
                reference, null, 70L, WalletMovementDirection.RESOLVE, new BigDecimal("1250"), "0712345678");
        WalletResponse sender = wallet(7L, 70L, "Awa", "Kouassi", "+2250701020304", "10000");
        WalletResponse recipient = wallet(8L, 80L, "Moussa", "Traore", "+2250712345678", "5000");
        when(walletService.getByUserId(70L)).thenReturn(sender);
        when(walletService.getByPhoneNumber("0712345678")).thenReturn(recipient);
        when(walletService.debit(7L, command.amount(), reference)).thenReturn(sender);

        listener.handle(command);

        InOrder order = inOrder(walletService);
        order.verify(walletService).getByUserId(70L);
        order.verify(walletService).getByPhoneNumber("0712345678");
        verify(walletService, never()).debit(anyLong(), any(), any());
        verify(walletService, never()).credit(anyLong(), any(), any());
        verify(rabbitTemplate).convertAndSend(
                RabbitMqConfiguration.EXCHANGE,
                RabbitMqConfiguration.MOVEMENT_RESULT_ROUTING_KEY,
                WalletMovementResult.resolved(reference, snapshot(sender), snapshot(recipient)),
                any(MessagePostProcessor.class));
    }

    @Test
    void doesNotDebitWhenTheResolvedRecipientIsTheSender() {
        UUID reference = UUID.randomUUID();
        WalletMovementCommand command = new WalletMovementCommand(
                reference, null, 70L, WalletMovementDirection.RESOLVE, new BigDecimal("1250"), "0701020304");
        WalletResponse wallet = wallet(7L, 70L, "Awa", "Kouassi", "+2250701020304", "10000");
        when(walletService.getByUserId(70L)).thenReturn(wallet);
        when(walletService.getByPhoneNumber("0701020304")).thenReturn(wallet);

        listener.handle(command);

        verify(walletService, never()).debit(anyLong(), any(), any());
        verify(rabbitTemplate).convertAndSend(
                RabbitMqConfiguration.EXCHANGE,
                RabbitMqConfiguration.MOVEMENT_RESULT_ROUTING_KEY,
                WalletMovementResult.failed(reference, "BUSINESS_RULE",
                        "Vous ne pouvez pas vous envoyer de l'argent à vous-même",
                        snapshot(wallet), snapshot(wallet)),
                any(MessagePostProcessor.class));
    }

    @Test
    void doesNotDebitWhenTheTransferRecipientDoesNotExist() {
        UUID reference = UUID.randomUUID();
        WalletMovementCommand command = new WalletMovementCommand(
                reference, null, 70L, WalletMovementDirection.RESOLVE, new BigDecimal("1250"), "0712345678");
        WalletResponse sender = wallet(7L, 70L, "Awa", "Kouassi", "+2250701020304", "10000");
        when(walletService.getByUserId(70L)).thenReturn(sender);
        when(walletService.getByPhoneNumber("0712345678"))
                .thenThrow(new ResourceNotFoundException("Wallet", "0712345678"));

        listener.handle(command);

        verify(walletService, never()).debit(anyLong(), any(), any());
        verify(rabbitTemplate).convertAndSend(
                RabbitMqConfiguration.EXCHANGE,
                RabbitMqConfiguration.MOVEMENT_RESULT_ROUTING_KEY,
                WalletMovementResult.failed(reference, "WALLET_NOT_FOUND",
                        "Wallet introuvable (id=0712345678)", snapshot(sender), null),
                any(MessagePostProcessor.class));
    }

    private static WalletResponse wallet(Long id, Long userId, String firstName, String lastName,
                                         String phoneNumber, String balance) {
        return new WalletResponse(id, userId, new BigDecimal(balance), "XOF", null,
                firstName, lastName, phoneNumber);
    }

    private static WalletSnapshot snapshot(WalletResponse wallet) {
        return new WalletSnapshot(wallet.id(), wallet.userId(), wallet.ownerFirstName(),
                wallet.ownerLastName(), wallet.ownerPhoneNumber());
    }
}
