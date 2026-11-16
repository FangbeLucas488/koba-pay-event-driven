package ci.architectjuniors.kobapay.transmngt.service.transferReversal;

import ci.architectjuniors.kobapay.transmngt.model.dto.TransactionResponse;
import ci.architectjuniors.kobapay.transmngt.model.mapper.TransactionMapper;
import ci.architectjuniors.kobapay.transmngt.service.WalletMovementPublisher;
import ci.architectjuniors.kobapay.transmngt.service.transferReversal.TransferReversalRecorder.ReversalClaim;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TransferReversalServiceImpl implements TransferReversalService {

    private final TransferReversalRecorder reversalRecorder;
    private final WalletMovementPublisher movementPublisher;
    private final TransactionMapper mapper;

    @Override
    public TransactionResponse reverse(UUID transferReference) {
        ReversalClaim claim = reversalRecorder.claim(transferReference);
        movementPublisher.publish(claim.recipientDebit());
        return mapper.toResponse(claim.senderRefund());
    }
}
