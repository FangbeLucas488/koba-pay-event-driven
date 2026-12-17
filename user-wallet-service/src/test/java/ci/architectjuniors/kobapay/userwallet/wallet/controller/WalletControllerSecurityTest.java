package ci.architectjuniors.kobapay.userwallet.wallet.controller;

import ci.architectjuniors.kobapay.common.security.KeycloakJwtAuthenticationConverter;
import ci.architectjuniors.kobapay.common.security.Role;
import ci.architectjuniors.kobapay.common.security.SecurityErrorHandler;
import ci.architectjuniors.kobapay.userwallet.configuration.SecurityConfig;
import ci.architectjuniors.kobapay.userwallet.configuration.security.WalletSecurity;
import ci.architectjuniors.kobapay.userwallet.controller.WalletController;
import ci.architectjuniors.kobapay.userwallet.repository.WalletRepository;
import ci.architectjuniors.kobapay.userwallet.service.wallet.WalletService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static ci.architectjuniors.kobapay.userwallet.support.TestTokens.user;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Who may read a wallet (role / ownership). Balances are never moved over HTTP (see WalletMovementProcessor).
 * Signature, issuer and audience are checked by Spring's JwtDecoder (mocked here).
 */
@WebMvcTest(WalletController.class)
@Import({SecurityConfig.class, KeycloakJwtAuthenticationConverter.class, SecurityErrorHandler.class,
        WalletSecurity.class})
class WalletControllerSecurityTest {

    @Autowired
    MockMvc mvc;
    @MockitoBean
    WalletService walletService;
    @MockitoBean
    WalletRepository walletRepository;
    @MockitoBean
    JwtDecoder jwtDecoder;

    @Test
    void noToken_returns401() throws Exception {
        mvc.perform(get("/wallets/1")).andExpect(status().isUnauthorized());
    }

    @Test
    void owner_canReadOwnWallet() throws Exception {
        when(walletRepository.existsByIdAndUserId(1L, 10L)).thenReturn(true);

        mvc.perform(get("/wallets/1").with(user(10L, Role.USER))).andExpect(status().isOk());
    }

    @Test
    void nonOwner_cannotReadAnotherWallet_returns403() throws Exception {
        when(walletRepository.existsByIdAndUserId(1L, 99L)).thenReturn(false);

        mvc.perform(get("/wallets/1").with(user(99L, Role.USER))).andExpect(status().isForbidden());
    }

    @Test
    void user_cannotListAllWallets_returns403() throws Exception {
        mvc.perform(get("/wallets").with(user(10L, Role.USER))).andExpect(status().isForbidden());
    }

    @Test
    void admin_canListAllWallets() throws Exception {
        mvc.perform(get("/wallets").with(user(1L, Role.ADMIN))).andExpect(status().isOk());
    }
}
