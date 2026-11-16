package ci.architectjuniors.kobapay.transmngt.controller;

import ci.architectjuniors.kobapay.common.exception.ApiError;
import ci.architectjuniors.kobapay.transmngt.model.dto.TransactionResponse;
import ci.architectjuniors.kobapay.transmngt.service.transferReversal.TransferReversalService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.UUID;

/**
 * Back-office endpoint used by an administrator after a customer reports a transfer to the wrong person.
 */
@RestController
@RequestMapping("/transfers")
@RequiredArgsConstructor
@Tag(name = "Transfers", description = "Money transfers between KobaPay users")
public class TransferReversalController {

    private final TransferReversalService transferReversalService;

    /**
     * Reverses an eligible transfer and returns the sender's refund transaction.
     */
    @Operation(summary = "Reverse a transfer (admin only)", description = "Asynchronously takes the money back from the recipient and then refunds the sender. "
            + "Only the sender's last transaction can be reversed, only once, and only if the recipient "
            + "has enough balance when the movement is processed. The original transactions are kept and flagged as reversed. "
            + "Returns the refund transaction of the sender.")
    @ApiResponses({
            @ApiResponse(responseCode = "202", description = "Reversal accepted; sender-side refund is PENDING", content = @Content(schema = @Schema(implementation = TransactionResponse.class))),
            @ApiResponse(responseCode = "404", description = "Transfer not found", content = @Content(schema = @Schema(implementation = ApiError.class))),
            @ApiResponse(responseCode = "409", description = "Already reversed, not the sender's last transaction, or concurrent balance update", content = @Content(schema = @Schema(implementation = ApiError.class)))
    })
    @PreAuthorize("hasRole('ADMIN') and hasAuthority('SCOPE_transfer:reverse')")
    @PostMapping("/{transferReference}/reversal")
    public ResponseEntity<TransactionResponse> reverse(@PathVariable UUID transferReference) {
        TransactionResponse refund = transferReversalService.reverse(transferReference);
        URI location = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/api/v1/transactions/{id}").buildAndExpand(refund.id()).toUri();
        return ResponseEntity.accepted().location(location).body(refund);
    }
}
