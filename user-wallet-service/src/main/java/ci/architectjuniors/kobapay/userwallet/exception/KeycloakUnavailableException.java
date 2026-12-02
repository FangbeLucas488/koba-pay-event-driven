package ci.architectjuniors.kobapay.userwallet.exception;

/**
 * Transient Keycloak failure: connection refused or lost, timeout, or an HTTP 429/500/502/503/504 answer. Trying
 * again a moment later can succeed, which is why the Resilience4j retry of the Keycloak calls retries this
 * exception (and only this one among the Keycloak failures). Like its parent, it is mapped to HTTP 503.
 */
public class KeycloakUnavailableException extends KeycloakException {

    public KeycloakUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
