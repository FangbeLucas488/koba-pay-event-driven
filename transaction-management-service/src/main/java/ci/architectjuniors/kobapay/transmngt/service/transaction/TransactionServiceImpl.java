package ci.architectjuniors.kobapay.transmngt.service.transaction;

import ci.architectjuniors.kobapay.common.dto.PageResponse;
import ci.architectjuniors.kobapay.common.exception.BusinessRuleException;
import ci.architectjuniors.kobapay.common.exception.MessagingUnavailableException;
import ci.architectjuniors.kobapay.common.exception.ResourceNotFoundException;
import ci.architectjuniors.kobapay.transmngt.model.dto.MyTransactionRequest;
import ci.architectjuniors.kobapay.transmngt.model.dto.TransactionCreateRequest;
import ci.architectjuniors.kobapay.transmngt.model.dto.TransactionResponse;
import ci.architectjuniors.kobapay.transmngt.model.dto.TransactionUpdateRequest;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionEntity;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionStatus;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionType;
import ci.architectjuniors.kobapay.transmngt.model.mapper.TransactionMapper;
import ci.architectjuniors.kobapay.transmngt.repository.TransactionRepository;
import ci.architectjuniors.kobapay.transmngt.service.LegDraft;
import ci.architectjuniors.kobapay.transmngt.service.WalletMovementPublisher;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TransactionServiceImpl implements TransactionService {

    private static final String RESOURCE = "Transaction";
    private static final String FAILURE_MESSAGING_UNAVAILABLE = "Messaging unavailable: the movement was not sent";

    private final TransactionRepository transactionRepository;
    private final TransactionRecorder recorder;
    private final WalletMovementPublisher movementPublisher;
    private final TransactionMapper mapper;

    @Override
    public TransactionResponse create(TransactionCreateRequest request) {
        TransactionEntity pending = recorder.open(
                LegDraft.regular(request.walletId(), null, request.type(),
                        request.amount(), request.description()));
        publishOrFail(pending);
        return mapper.toResponse(pending);
    }

    @Override
    public TransactionResponse createForUser(Long userId, MyTransactionRequest request) {
        TransactionEntity pending = recorder.open(
                LegDraft.regular(null, userId, request.type(), request.amount(), request.description()));
        publishOrFail(pending);
        return mapper.toResponse(pending);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<TransactionResponse> findByWallet(Long walletId, Pageable pageable) {
        return PageResponse.from(
                transactionRepository.findByWalletIdOrderByCreatedAtDesc(walletId, pageable)
                        .map(mapper::toResponse));
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<TransactionResponse> findByUser(Long userId, Pageable pageable) {
        return PageResponse.from(
                transactionRepository.findByUserIdOrderByCreatedAtDesc(userId, pageable)
                        .map(mapper::toResponse));
    }

    @Override
    @Transactional(readOnly = true)
    public TransactionResponse getById(Long id) {
        return mapper.toResponse(findOrThrow(id));
    }

    @Override
    @Transactional(readOnly = true)
    public TransactionResponse getByReference(UUID reference) {
        return transactionRepository.findByReference(reference)
                .map(mapper::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException(RESOURCE + " (référence)", reference));
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<TransactionResponse> findAll(String search, TransactionType type, Pageable pageable) {
        String s = search == null ? "" : search.trim();
        String term = s.isEmpty() ? "" : "%" + s.toLowerCase(Locale.ROOT) + "%";
        return PageResponse.from(transactionRepository.search(type, term, pageable).map(mapper::toResponse));
    }

    @Override
    @Transactional
    public TransactionResponse updateDescription(Long id, TransactionUpdateRequest request) {
        TransactionEntity transaction = findOrThrow(id);
        transaction.setDescription(request.description());
        return mapper.toResponse(transaction);
    }

    @Override
    @Transactional
    public void delete(Long id) {
        TransactionEntity transaction = findOrThrow(id);
        if (transaction.getStatus() == TransactionStatus.SUCCESS) {
            throw new BusinessRuleException(
                    "Une transaction aboutie (SUCCESS) est immuable et ne peut pas être supprimée");
        }
        transactionRepository.delete(transaction);
    }

    /**
     * Publishes the command of a freshly recorded transaction. When the broker or Keycloak is down the command never
     * left: the transaction is failed instead of staying PENDING forever, and the caller gets a 503.
     */
    private void publishOrFail(TransactionEntity pending) {
        try {
            movementPublisher.publish(pending);
        } catch (MessagingUnavailableException unavailable) {
            recorder.markFailed(pending.getId(), FAILURE_MESSAGING_UNAVAILABLE);
            throw unavailable;
        }
    }

    private TransactionEntity findOrThrow(Long id) {
        return transactionRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(RESOURCE, id));
    }
}
