package com.example.salaryadvance.auth;

import com.example.salaryadvance.common.TooManyRequestsException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * An MVC interceptor (not a servlet filter) so the 429 goes through GlobalExceptionHandler and has the same
 * ProblemDetail shape as every other error. Uses the socket address: X-Forwarded-For is client-controlled and
 * must not be trusted unless the server is configured for a known proxy (server.forward-headers-strategy).
 */
@Component
public class IpRateLimitInterceptor implements HandlerInterceptor {

    private final IpRateLimitTx rateLimit;

    public IpRateLimitInterceptor(IpRateLimitTx rateLimit) {
        this.rateLimit = rateLimit;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        long retryAfter = rateLimit.hit(request.getRemoteAddr());
        if (retryAfter > 0) {
            throw new TooManyRequestsException("Too many requests. Try again later.", retryAfter);
        }
        return true;
    }
}
