package ci.architectjuniors.kobapay.transmngt.service.transfer;

import ci.architectjuniors.kobapay.transmngt.model.dto.TransactionResponse;
import ci.architectjuniors.kobapay.transmngt.model.dto.TransferRequest;

public interface TransferService {

    /**
     * Starts an asynchronous transfer. The sender withdrawal is published first, and its result
     * drives the recipient credit or a compensating movement.
     */
    TransactionResponse transfer(Long senderUserId, TransferRequest request);
}
