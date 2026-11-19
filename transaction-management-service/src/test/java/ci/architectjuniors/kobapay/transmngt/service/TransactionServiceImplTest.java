package ci.architectjuniors.kobapay.transmngt.service;

import ci.architectjuniors.kobapay.transmngt.model.dto.MyTransactionRequest;
import ci.architectjuniors.kobapay.transmngt.model.dto.TransactionCreateRequest;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionStatus;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionType;
import ci.architectjuniors.kobapay.transmngt.model.mapper.TransactionMapper;
import ci.architectjuniors.kobapay.transmngt.repository.TransactionRepository;
import ci.architectjuniors.kobapay.transmngt.service.transaction.TransactionRecorder;
import ci.architectjuniors.kobapay.transmngt.service.transaction.TransactionServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.mockito.ArgumentCaptor;

import static ci.architectjuniors.kobapay.transmngt.service.ServiceTestData.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class TransactionServiceImplTest {

    private final TransactionRepository transactionRepository = mock(TransactionRepository.class);
    private final TransactionRecorder recorder = mock(TransactionRecorder.class);
    private final WalletMovementPublisher movementPublisher = mock(WalletMovementPublisher.class);
    private final TransactionMapper mapper = mock(TransactionMapper.class);
    private TransactionServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new TransactionServiceImpl(
                transactionRepository, recorder, movementPublisher, mapper);
    }

    @Test
    void createsPendingTransactionByWalletIdWithoutLookingUpTheWallet() {
        var wallet = awa();
        var pending = leg(100L, wallet, TransactionType.DEPOSIT, TransactionStatus.PENDING);
        var expected = response(100L);
        when(recorder.open(any(LegDraft.class))).thenReturn(pending);
        when(mapper.toResponse(pending)).thenReturn(expected);

        assertThat(service.create(new TransactionCreateRequest(1L, TransactionType.DEPOSIT, AMOUNT, "Dépôt")))
                .isSameAs(expected);

        verify(movementPublisher).publish(pending);
        ArgumentCaptor<LegDraft> draft = ArgumentCaptor.forClass(LegDraft.class);
        verify(recorder).open(draft.capture());
        assertThat(draft.getValue().walletId()).isEqualTo(1L);
        assertThat(draft.getValue().userId()).isNull();
        verifyNoInteractions(transactionRepository);
    }

    @Test
    void createsMyTransactionByUserIdWithoutLookingUpTheWallet() {
        var pending = new ci.architectjuniors.kobapay.transmngt.model.entity.TransactionEntity();
        pending.setId(100L);
        pending.setUserId(10L);
        pending.setType(TransactionType.DEPOSIT);
        pending.setStatus(TransactionStatus.PENDING);
        when(recorder.open(any(LegDraft.class))).thenReturn(pending);
        when(mapper.toResponse(pending)).thenReturn(response(100L));

        service.createForUser(10L, new MyTransactionRequest(TransactionType.DEPOSIT, AMOUNT, "Dépôt"));

        ArgumentCaptor<LegDraft> draft = ArgumentCaptor.forClass(LegDraft.class);
        verify(recorder).open(draft.capture());
        assertThat(draft.getValue().walletId()).isNull();
        assertThat(draft.getValue().userId()).isEqualTo(10L);
        verify(movementPublisher).publish(pending);
        verifyNoInteractions(transactionRepository);
    }
}
