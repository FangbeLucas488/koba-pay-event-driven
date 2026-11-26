package ci.architectjuniors.kobapay.common.exception;

/** A message could not be published: the broker or Keycloak (service token) is unreachable. Mapped to HTTP 503. */
public class MessagingUnavailableException extends RuntimeException {

    public MessagingUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
