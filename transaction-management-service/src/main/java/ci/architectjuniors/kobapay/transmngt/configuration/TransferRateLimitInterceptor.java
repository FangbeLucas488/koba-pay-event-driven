package ci.architectjuniors.kobapay.transmngt.configuration;

import ci.architectjuniors.kobapay.common.security.AuthUser;
import ci.architectjuniors.kobapay.transmngt.service.ratelimit.TransferRateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Counts the transfer attempts of the authenticated user before the controller
 * runs.
 * It runs after the Spring Security filters: an anonymous request is already
 * rejected with 401.
 */
@RequiredArgsConstructor
public class TransferRateLimitInterceptor implements HandlerInterceptor {

    private final TransferRateLimiter rateLimiter;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        // The same path also serves GET requests: only the creation of a transfer is
        // limited
        if (!HttpMethod.POST.matches(request.getMethod())) {
            return true;
        }
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AuthUser user && user.id() != null) {
            rateLimiter.acquire(user.id());
        }
        return true;
    }
}
