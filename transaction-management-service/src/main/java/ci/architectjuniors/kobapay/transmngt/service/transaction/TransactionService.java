package ci.architectjuniors.kobapay.transmngt.service.transaction;

import ci.architectjuniors.kobapay.common.dto.PageResponse;
import ci.architectjuniors.kobapay.transmngt.model.dto.MyTransactionRequest;
import ci.architectjuniors.kobapay.transmngt.model.dto.TransactionCreateRequest;
import ci.architectjuniors.kobapay.transmngt.model.dto.TransactionResponse;
import ci.architectjuniors.kobapay.transmngt.model.dto.TransactionUpdateRequest;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionType;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

public interface TransactionService {

    TransactionResponse create(TransactionCreateRequest request);

    TransactionResponse createForUser(Long userId, MyTransactionRequest request);

    TransactionResponse getById(Long id);

    TransactionResponse getByReference(UUID reference);

    PageResponse<TransactionResponse> findAll(String search, TransactionType type, Pageable pageable);

    PageResponse<TransactionResponse> findByWallet(Long walletId, Pageable pageable);

    PageResponse<TransactionResponse> findByUser(Long userId, Pageable pageable);

    TransactionResponse updateDescription(Long id, TransactionUpdateRequest request);

    void delete(Long id);
}
