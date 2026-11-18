package ci.architectjuniors.kobapay.transmngt.service;

import ci.architectjuniors.kobapay.common.exception.ResourceNotFoundException;
import ci.architectjuniors.kobapay.transmngt.model.dto.TransactionCreateRequest;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionStatus;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionType;
import ci.architectjuniors.kobapay.transmngt.model.mapper.TransactionMapper;
import ci.architectjuniors.kobapay.transmngt.repository.TransactionRepository;
import ci.architectjuniors.kobapay.transmngt.service.transaction.TransactionRecorder;
import ci.architectjuniors.kobapay.transmngt.service.transaction.TransactionServiceImpl;
import ci.architectjuniors.kobapay.transmngt.service.user.UserWalletClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static ci.architectjuniors.kobapay.transmngt.service.ServiceTestData.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class TransactionServiceImplTest {

    private final TransactionRepository transactionRepository = mock(TransactionRepository.class);
    private final UserWalletClient userWalletClient = mock(UserWalletClient.class);
    private final TransactionRecorder recorder = mock(TransactionRecorder.class);
    private final WalletMovementPublisher movementPublisher = mock(WalletMovementPublisher.class);
    private final TransactionMapper mapper = mock(TransactionMapper.class);
    private TransactionServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new TransactionServiceImpl(
                transactionRepository, userWalletClient, recorder, movementPublisher, mapper);
    }

    @Test
    void createsPendingTransactionAndPublishesItWithoutWaitingForWalletResult() {
        var wallet = awa();
        var pending = leg(100L, wallet, TransactionType.DEPOSIT, TransactionStatus.PENDING);
        var expected = response(100L);
        when(userWalletClient.getWallet(1L)).thenReturn(wallet);
        when(recorder.open(any(LegDraft.class))).thenReturn(pending);
        when(mapper.toResponse(pending)).thenReturn(expected);

        assertThat(service.create(new TransactionCreateRequest(1L, TransactionType.DEPOSIT, AMOUNT, "Dépôt")))
                .isSameAs(expected);

        verify(movementPublisher).publish(pending);
        verifyNoInteractions(transactionRepository);
    }

    @Test
    void doesNotPersistOrPublishWhenWalletLookupFails() {
        when(userWalletClient.getWallet(9L)).thenThrow(new ResourceNotFoundException("Portefeuille", 9L));

        assertThatThrownBy(() -> service.create(
                new TransactionCreateRequest(9L, TransactionType.DEPOSIT, AMOUNT, null)))
                .isInstanceOf(ResourceNotFoundException.class);

        verifyNoInteractions(recorder, movementPublisher);
    }
}
