package ci.architectjuniors.kobapay.transmngt.service.transfer;

import ci.architectjuniors.kobapay.transmngt.model.dto.TransactionResponse;
import ci.architectjuniors.kobapay.transmngt.model.dto.TransferRequest;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionEntity;
import ci.architectjuniors.kobapay.transmngt.model.mapper.TransactionMapper;
import ci.architectjuniors.kobapay.transmngt.service.LegDraft;
import ci.architectjuniors.kobapay.transmngt.service.WalletMovementPublisher;
import ci.architectjuniors.kobapay.transmngt.service.transaction.TransactionRecorder;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TransferServiceImpl implements TransferService {

    private final TransactionRecorder recorder;
    private final WalletMovementPublisher movementPublisher;
    private final TransactionMapper mapper;

    @Override
    public TransactionResponse transfer(Long senderUserId, TransferRequest request) {
        UUID transferReference = UUID.randomUUID();
        List<TransactionEntity> legs = recorder.openAll(
                LegDraft.transferRequestDebit(
                        senderUserId, request.recipientPhoneNumber(), request.amount(), transferReference),
                LegDraft.transferRequestCredit(request.amount(), transferReference)
        );

        TransactionEntity debitLeg = legs.get(0);
        movementPublisher.publishTransferResolution(debitLeg);
        return mapper.toResponse(debitLeg);
    }
}
