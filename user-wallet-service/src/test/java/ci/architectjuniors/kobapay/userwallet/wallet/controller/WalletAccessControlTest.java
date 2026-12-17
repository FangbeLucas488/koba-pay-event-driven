package ci.architectjuniors.kobapay.userwallet.wallet.controller;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import ci.architectjuniors.kobapay.common.security.KeycloakJwtAuthenticationConverter;
import ci.architectjuniors.kobapay.common.security.Role;
import ci.architectjuniors.kobapay.common.security.SecurityErrorHandler;
import ci.architectjuniors.kobapay.userwallet.configuration.SecurityConfig;
import ci.architectjuniors.kobapay.userwallet.configuration.security.WalletSecurity;
import ci.architectjuniors.kobapay.userwallet.controller.WalletController;
import ci.architectjuniors.kobapay.userwallet.repository.WalletRepository;
import ci.architectjuniors.kobapay.userwallet.service.wallet.WalletService;

/**
 * Proof, through the REAL security filter chain, of the three access rules of a wallet:
 * no token is a 401, a valid token of another user is a 403, the owner gets the wallet.
 *
 * <p>The token travels in the {@code Authorization: Bearer} header, so it goes through the bearer token filter, the
 * {@link KeycloakJwtAuthenticationConverter} and the {@code @PreAuthorize} ownership check, exactly as in production.
 * Only the signature check is replaced (the {@link JwtDecoder} is mocked).
 *
 * <p>{@code SecurityMockMvcRequestPostProcessors.jwt()} is deliberately not used here: it puts a
 * {@code JwtAuthenticationToken} (principal = the {@code Jwt}) straight in the security context and skips the
 * converter, so the principal would not be an {@code AuthUser} and the ownership rule could not be exercised.
 */
@WebMvcTest(WalletController.class)
@Import({SecurityConfig.class, KeycloakJwtAuthenticationConverter.class, SecurityErrorHandler.class,
        WalletSecurity.class})
class WalletAccessControlTest {

    private static final long WALLET_ID = 1L;
    private static final long OWNER_ID = 10L;
    private static final long OTHER_USER_ID = 99L;

    @Autowired
    MockMvc mvc;
    @MockitoBean
    WalletService walletService;
    @MockitoBean
    WalletRepository walletRepository;
    @MockitoBean
    JwtDecoder jwtDecoder;

    @Test
    void requestWithoutToken_returns401() throws Exception {
        mvc.perform(get("/wallets/{id}", WALLET_ID)).andExpect(status().isUnauthorized());

        verifyNoInteractions(walletService);
    }

    @Test
    void requestWithForgedToken_returns401() throws Exception {
        when(jwtDecoder.decode("forged-token")).thenThrow(new BadJwtException("Invalid signature"));

        mvc.perform(get("/wallets/{id}", WALLET_ID).header(HttpHeaders.AUTHORIZATION, "Bearer forged-token"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(walletService);
    }

    @Test
    void validTokenOfAnotherUser_returns403() throws Exception {
        acceptToken("token-of-other-user", OTHER_USER_ID);
        when(walletRepository.existsByIdAndUserId(WALLET_ID, OTHER_USER_ID)).thenReturn(false);

        mvc.perform(get("/wallets/{id}", WALLET_ID).header(HttpHeaders.AUTHORIZATION, "Bearer token-of-other-user"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(walletService);
    }

    @Test
    void validTokenOfTheOwner_returns200() throws Exception {
        acceptToken("token-of-owner", OWNER_ID);
        when(walletRepository.existsByIdAndUserId(WALLET_ID, OWNER_ID)).thenReturn(true);

        mvc.perform(get("/wallets/{id}", WALLET_ID).header(HttpHeaders.AUTHORIZATION, "Bearer token-of-owner"))
                .andExpect(status().isOk());
    }

    /** Makes the mocked decoder accept {@code tokenValue} as a token Keycloak issued to a regular user. */
    private void acceptToken(String tokenValue, long userId) {
        Instant now = Instant.now();
        Jwt jwt = Jwt.withTokenValue(tokenValue)
                .header("alg", "RS256")
                .subject("kc-" + userId)
                .claim("user_id", userId)
                .claim("realm_access", Map.of("roles", List.of(Role.USER.name())))
                .issuedAt(now)
                .expiresAt(now.plusSeconds(300))
                .build();
        when(jwtDecoder.decode(tokenValue)).thenReturn(jwt);
    }
}
