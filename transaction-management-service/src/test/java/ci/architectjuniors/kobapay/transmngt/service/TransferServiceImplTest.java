package ci.architectjuniors.kobapay.transmngt.service;

import ci.architectjuniors.kobapay.common.exception.BusinessRuleException;
import ci.architectjuniors.kobapay.transmngt.model.dto.TransferRequest;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionStatus;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionType;
import ci.architectjuniors.kobapay.transmngt.model.mapper.TransactionMapper;
import ci.architectjuniors.kobapay.transmngt.service.transaction.TransactionRecorder;
import ci.architectjuniors.kobapay.transmngt.service.transfer.TransferServiceImpl;
import ci.architectjuniors.kobapay.transmngt.service.user.UserWalletClient;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static ci.architectjuniors.kobapay.transmngt.service.ServiceTestData.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class TransferServiceImplTest {

    private final UserWalletClient userWalletClient = mock(UserWalletClient.class);
    private final TransactionRecorder recorder = mock(TransactionRecorder.class);
    private final WalletMovementPublisher movementPublisher = mock(WalletMovementPublisher.class);
    private final TransactionMapper mapper = mock(TransactionMapper.class);

    @Test
    void transferOpensBothPendingLegsAndPublishesOnlyTheSenderDebit() {
        var debit = transferLeg(100L, awa(), TransactionType.WITHDRAWAL,
                TransactionStatus.PENDING, moussa(), UUID.randomUUID());
        var credit = transferLeg(101L, moussa(), TransactionType.DEPOSIT,
                TransactionStatus.PENDING, awa(), UUID.randomUUID());
        var expected = response(100L);
        when(userWalletClient.getWalletByUserId(10L)).thenReturn(awa());
        when(userWalletClient.getWalletByPhoneNumber("0712345678")).thenReturn(moussa());
        when(recorder.openAll(any(LegDraft.class), any(LegDraft.class))).thenReturn(List.of(debit, credit));
        when(mapper.toResponse(debit)).thenReturn(expected);

        assertThat(new TransferServiceImpl(userWalletClient, recorder, movementPublisher, mapper)
                .transfer(10L, new TransferRequest("0712345678", AMOUNT))).isSameAs(expected);

        verify(movementPublisher).publish(debit);
        verify(movementPublisher, never()).publish(credit);
    }

    @Test
    void refusesSelfTransferBeforeRecordingOrPublishing() {
        when(userWalletClient.getWalletByUserId(10L)).thenReturn(awa());
        when(userWalletClient.getWalletByPhoneNumber("0712345678")).thenReturn(awa());

        assertThatThrownBy(() -> new TransferServiceImpl(userWalletClient, recorder, movementPublisher,
                mapper).transfer(10L, new TransferRequest("0712345678", AMOUNT)))
                .isInstanceOf(BusinessRuleException.class);

        verifyNoInteractions(recorder, movementPublisher);
    }
}
