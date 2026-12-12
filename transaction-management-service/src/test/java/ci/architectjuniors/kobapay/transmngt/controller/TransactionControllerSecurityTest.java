package ci.architectjuniors.kobapay.transmngt.controller;

import ci.architectjuniors.kobapay.common.security.KeycloakJwtAuthenticationConverter;
import ci.architectjuniors.kobapay.common.security.Role;
import ci.architectjuniors.kobapay.common.security.SecurityErrorHandler;
import ci.architectjuniors.kobapay.transmngt.configuration.RateLimitConfiguration;
import ci.architectjuniors.kobapay.transmngt.configuration.SecurityConfig;
import ci.architectjuniors.kobapay.transmngt.configuration.security.TransactionSecurity;
import ci.architectjuniors.kobapay.transmngt.exception.RateLimitExceededException;
import ci.architectjuniors.kobapay.transmngt.repository.TransactionRepository;
import ci.architectjuniors.kobapay.transmngt.service.ratelimit.TransferRateLimiter;
import ci.architectjuniors.kobapay.transmngt.service.transaction.TransactionService;
import ci.architectjuniors.kobapay.transmngt.service.transfer.TransferService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static ci.architectjuniors.kobapay.transmngt.support.TestTokens.user;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Who may read a transaction (ownership), who may send a transfer (scope) and the transfer rate limit.
 * Signature, issuer and audience are checked by Spring's JwtDecoder (mocked here).
 */
@WebMvcTest({TransactionController.class, TransferController.class})
@Import({SecurityConfig.class, KeycloakJwtAuthenticationConverter.class, SecurityErrorHandler.class,
        TransactionSecurity.class, RateLimitConfiguration.class})
class TransactionControllerSecurityTest {

    private static final String TRANSFER_BODY = "{\"recipientPhoneNumber\":\"0712345678\",\"amount\":5000}";

    @Autowired
    MockMvc mvc;
    @MockitoBean
    TransactionService transactionService;
    @MockitoBean
    TransferService transferService;
    @MockitoBean
    TransactionRepository transactionRepository;
    @MockitoBean
    TransferRateLimiter rateLimiter;
    @MockitoBean
    JwtDecoder jwtDecoder;

    @Test
    void noToken_returns401() throws Exception {
        mvc.perform(get("/transactions/1")).andExpect(status().isUnauthorized());
    }

    @Test
    void owner_canReadOwnTransaction() throws Exception {
        when(transactionRepository.existsByIdAndUserId(1L, 10L)).thenReturn(true);
        when(transactionService.getById(1L)).thenReturn(ControllerTestSupport.deposit(1L));

        mvc.perform(get("/transactions/1").with(user(10L, Role.USER))).andExpect(status().isOk());
    }

    @Test
    void nonOwner_cannotReadAnotherTransaction_returns403() throws Exception {
        when(transactionRepository.existsByIdAndUserId(1L, 99L)).thenReturn(false);

        mvc.perform(get("/transactions/1").with(user(99L, Role.USER))).andExpect(status().isForbidden());
    }

    @Test
    void transfer_withoutTransferScope_returns403() throws Exception {
        mvc.perform(post("/transfers").with(user(10L, Role.USER))
                        .contentType(MediaType.APPLICATION_JSON).content(TRANSFER_BODY))
                .andExpect(status().isForbidden());
    }

    @Test
    void transfer_withTransferScope_returns202() throws Exception {
        when(transferService.transfer(eq(10L), any())).thenReturn(ControllerTestSupport.pendingDeposit(100L));

        mvc.perform(post("/transfers").with(user(10L, Role.USER, "transfer:send"))
                        .contentType(MediaType.APPLICATION_JSON).content(TRANSFER_BODY))
                .andExpect(status().isAccepted());
    }

    @Test
    void transfer_overTheRateLimit_returns429WithRetryAfter() throws Exception {
        doThrow(new RateLimitExceededException(42)).when(rateLimiter).acquire(10L);

        mvc.perform(post("/transfers").with(user(10L, Role.USER, "transfer:send"))
                        .contentType(MediaType.APPLICATION_JSON).content(TRANSFER_BODY))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "42"));
    }
}
