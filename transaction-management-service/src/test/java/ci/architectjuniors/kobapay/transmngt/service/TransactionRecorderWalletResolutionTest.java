package ci.architectjuniors.kobapay.transmngt.service;

import ci.architectjuniors.kobapay.common.event.WalletSnapshot;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionEntity;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionType;
import ci.architectjuniors.kobapay.transmngt.repository.TransactionRepository;
import ci.architectjuniors.kobapay.transmngt.service.transaction.TransactionRecorder;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TransactionRecorderWalletResolutionTest {

    private final TransactionRepository repository = mock(TransactionRepository.class);
    private final TransactionRecorder recorder = new TransactionRecorder(repository);

    @Test
    void resolvesBothWalletsAndCounterpartiesForPendingTransferLegs() {
        UUID transferReference = UUID.randomUUID();
        TransactionEntity debit = leg(TransactionType.WITHDRAWAL);
        TransactionEntity credit = leg(TransactionType.DEPOSIT);
        WalletSnapshot sender = new WalletSnapshot(7L, 70L, "Awa", "Kouassi", "+2250701020304");
        WalletSnapshot recipient = new WalletSnapshot(8L, 80L, "Moussa", "Traore", "+2250712345678");
        when(repository.findAllByTransferReference(transferReference)).thenReturn(List.of(debit, credit));

        recorder.resolveTransfer(transferReference, sender, recipient);

        assertThat(debit.getWalletId()).isEqualTo(7L);
        assertThat(debit.getUserId()).isEqualTo(70L);
        assertThat(debit.getCounterpartyWalletId()).isEqualTo(8L);
        assertThat(debit.getCounterpartyUserId()).isEqualTo(80L);
        assertThat(debit.getCounterpartyPhoneNumber()).isEqualTo("+2250712345678");
        assertThat(credit.getWalletId()).isEqualTo(8L);
        assertThat(credit.getUserId()).isEqualTo(80L);
        assertThat(credit.getCounterpartyWalletId()).isEqualTo(7L);
        assertThat(credit.getCounterpartyUserId()).isEqualTo(70L);
        assertThat(credit.getCounterpartyPhoneNumber()).isEqualTo("+2250701020304");
    }

    private static TransactionEntity leg(TransactionType type) {
        TransactionEntity leg = new TransactionEntity();
        leg.setType(type);
        return leg;
    }
}
