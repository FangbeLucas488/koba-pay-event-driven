package ci.architectjuniors.kobapay.transmngt.controller;

import ci.architectjuniors.kobapay.common.exception.ApiError;
import ci.architectjuniors.kobapay.common.security.AuthUser;
import ci.architectjuniors.kobapay.transmngt.model.dto.TransactionResponse;
import ci.architectjuniors.kobapay.transmngt.model.dto.TransferRequest;
import ci.architectjuniors.kobapay.transmngt.service.transfer.TransferService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;

@RestController
@RequestMapping("/transfers")
@RequiredArgsConstructor
@Tag(name = "Transfers", description = "Money transfers between KobaPay users")
public class TransferController {

    private final TransferService transferService;

    /**
     * Transfers money from the authenticated user to the requested recipient.
     */
    @Operation(summary = "Send money to another KobaPay user", description = "Asynchronously debits the authenticated user's wallet and then credits the wallet of the user owning the given "
            + "phone number. The sender is always the authenticated user. "
            + "The recipient sees a deposit mentioning the sender; the sender sees a withdrawal mentioning "
            + "the recipient. Returns the sender-side transaction.")
    @ApiResponses({
            @ApiResponse(responseCode = "202", description = "Transfer accepted; sender-side transaction is PENDING", content = @Content(schema = @Schema(implementation = TransactionResponse.class))),
            @ApiResponse(responseCode = "400", description = "Invalid data (phone number or amount)", content = @Content(schema = @Schema(implementation = ApiError.class))),
            @ApiResponse(responseCode = "401", description = "Not authenticated", content = @Content(schema = @Schema(implementation = ApiError.class))),
            @ApiResponse(responseCode = "404", description = "A wallet could not be found", content = @Content(schema = @Schema(implementation = ApiError.class))),
            @ApiResponse(responseCode = "409", description = "Unknown recipient, transfer to oneself, or concurrent balance update", content = @Content(schema = @Schema(implementation = ApiError.class)))
    })
    @PreAuthorize("hasAuthority('SCOPE_transfer:send')")
    @PostMapping
    public ResponseEntity<TransactionResponse> transfer(@Valid @RequestBody TransferRequest request,
                                                        @Parameter(hidden = true) @AuthenticationPrincipal AuthUser currentUser) {
        TransactionResponse sent = transferService.transfer(currentUser.id(), request);
        URI location = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/api/v1/transactions/{id}").buildAndExpand(sent.id()).toUri();
        return ResponseEntity.accepted().location(location).body(sent);
    }
}
