package ci.architectjuniors.kobapay.transmngt.exception;

import ci.architectjuniors.kobapay.common.exception.CommonExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Error mapping of this service: everything comes from the shared handler. The transfer rate limit (HTTP 429) is
 * applied by the gateway, so there is no handler for it here.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends CommonExceptionHandler {
}
