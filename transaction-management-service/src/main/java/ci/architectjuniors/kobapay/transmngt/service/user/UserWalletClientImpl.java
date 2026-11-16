package ci.architectjuniors.kobapay.transmngt.service.user;

import ci.architectjuniors.kobapay.common.exception.BusinessRuleException;
import ci.architectjuniors.kobapay.common.exception.ResourceNotFoundException;
import ci.architectjuniors.kobapay.transmngt.configuration.UserWalletClientProperties;
import ci.architectjuniors.kobapay.transmngt.exception.RemoteError;
import ci.architectjuniors.kobapay.transmngt.exception.UserWalletUnavailableException;
import ci.architectjuniors.kobapay.transmngt.model.dto.WalletView;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

import java.time.Duration;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.function.Supplier;

@Slf4j
@Component
@RequiredArgsConstructor
public class UserWalletClientImpl implements UserWalletClient {

    private static final String WALLET_RESOURCE = "Portefeuille";
    private static final String UNKNOWN_RECIPIENT = "Aucun compte KobaPay ne correspond à ce numéro";
    private static final Duration RETRY_BACKOFF = Duration.ofMillis(200);

    @Qualifier("userWalletWebClient")
    private final WebClient webClient;
    private final UserWalletClientProperties properties;

    @Override
    public WalletView getWallet(Long walletId) {
        return call(webClient.get()
                .uri("/wallets/{id}", walletId)
                .headers(h -> h.setBearerAuth(currentBearerToken()))
                .retrieve()
                .onStatus(HttpStatusCode::isError,
                        translateErrors(() -> new ResourceNotFoundException(WALLET_RESOURCE, walletId)))
                .bodyToMono(WalletView.class));
    }

    @Override
    public WalletView getWalletByUserId(Long userId) {
        return call(webClient.get()
                .uri("/wallets/users/{userId}", userId)
                .headers(h -> h.setBearerAuth(currentBearerToken()))
                .retrieve()
                .onStatus(HttpStatusCode::isError,
                        translateErrors(() -> new ResourceNotFoundException(
                                WALLET_RESOURCE + " de l'utilisateur", userId)))
                .bodyToMono(WalletView.class));
    }

    @Override
    public WalletView getWalletByPhoneNumber(String phoneNumber) {
        return call(webClient.get()
                .uri("/wallets/phone?phoneNumber={phoneNumber}", phoneNumber)
                .headers(h -> h.setBearerAuth(currentBearerToken()))
                .retrieve()
                .onStatus(HttpStatusCode::isError,
                        translateErrors(() -> new BusinessRuleException(UNKNOWN_RECIPIENT)))
                .bodyToMono(WalletView.class));
    }

    private static String currentBearerToken() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            String header = attributes.getRequest().getHeader(HttpHeaders.AUTHORIZATION);
            if (header != null && header.startsWith("Bearer ")) {
                return header.substring("Bearer ".length());
            }
        }
        throw new AccessDeniedException("Aucun jeton à transmettre à user-wallet-service");
    }

    private Function<ClientResponse, Mono<? extends Throwable>> translateErrors(
            Supplier<RuntimeException> onNotFound) {
        return response -> response.bodyToMono(RemoteError.class)
                .map(RemoteError::message)
                .onErrorResume(unreadableBody -> Mono.empty())
                .defaultIfEmpty("HTTP " + response.statusCode().value())
                .map(message -> toException(response.statusCode(), message, onNotFound));
    }

    private RuntimeException toException(HttpStatusCode status, String remoteMessage,
                                         Supplier<RuntimeException> onNotFound) {
        int code = status.value();
        return switch (code) {
            case 404 -> onNotFound.get();
            case 400, 409, 422 -> new BusinessRuleException(remoteMessage);
            case 401 -> new UserWalletUnavailableException(
                    "Authentification refusée par user-wallet-service (jeton invalide ou expiré)", null, false);
            case 403 -> new AccessDeniedException("Accès refusé par user-wallet-service");
            default -> new UserWalletUnavailableException(
                    "user-wallet-service a répondu HTTP " + code, null, true);
        };
    }

    private <T> T call(Mono<T> request) {
        T result = request
                .timeout(properties.responseTimeout())
                .onErrorMap(WebClientRequestException.class, UserWalletUnavailableException::new)
                .onErrorMap(TimeoutException.class, UserWalletUnavailableException::new)
                .retryWhen(Retry.backoff(properties.maxRetries(), RETRY_BACKOFF)
                        .filter(UserWalletClientImpl::isTransient)
                        .onRetryExhaustedThrow((spec, signal) -> signal.failure()))
                .block();
        if (result == null) {
            throw new UserWalletUnavailableException("Réponse vide de user-wallet-service", null, true);
        }
        return result;
    }

    private static boolean isTransient(Throwable failure) {
        return failure instanceof UserWalletUnavailableException unavailable && unavailable.isRetryable();
    }
}
