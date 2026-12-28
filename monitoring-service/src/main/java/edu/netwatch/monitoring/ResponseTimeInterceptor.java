package edu.netwatch.monitoring;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Spring MVC interceptor that adds {@code X-Response-Time} to every handled request and logs
 * the client IP forwarded by nginx ({@code X-Forwarded-For}, then {@code X-Real-IP}, then the
 * socket peer address).
 */
public class ResponseTimeInterceptor implements HandlerInterceptor {

    public static final String RESPONSE_TIME_HEADER = "X-Response-Time";
    private static final String START_NANOS_ATTRIBUTE =
            ResponseTimeInterceptor.class.getName() + ".startNanos";
    private static final Logger log = LoggerFactory.getLogger(ResponseTimeInterceptor.class);

    @Override
    public boolean preHandle(
            HttpServletRequest request,
            HttpServletResponse response,
            Object handler
    ) {
        request.setAttribute(START_NANOS_ATTRIBUTE, System.nanoTime());
        return true;
    }

    @Override
    public void afterCompletion(
            HttpServletRequest request,
            HttpServletResponse response,
            Object handler,
            Exception ex
    ) {
        Object start = request.getAttribute(START_NANOS_ATTRIBUTE);
        long elapsedNanos = start instanceof Long startNanos
                ? System.nanoTime() - startNanos
                : 0L;
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(Math.max(0L, elapsedNanos));
        response.setHeader(RESPONSE_TIME_HEADER, elapsedMillis + "ms");
        String forwardedFor = request.getHeader("X-Forwarded-For");
        String realIp = request.getHeader("X-Real-IP");
        String clientIp = resolveClientIp(forwardedFor, realIp, request.getRemoteAddr());
        log.info("HTTP {} {} completed status={} durationMs={} clientIp={} forwardedFor={}",
                request.getMethod(),
                request.getRequestURI(),
                response.getStatus(),
                elapsedMillis,
                clientIp,
                StringUtils.hasText(forwardedFor) ? forwardedFor : "-");
    }

    static String resolveClientIp(String forwardedFor, String realIp, String remoteAddr) {
        if (StringUtils.hasText(forwardedFor)) {
            String first = forwardedFor.split(",", 2)[0].trim();
            if (!first.isEmpty()) {
                return first;
            }
        }
        if (StringUtils.hasText(realIp)) {
            return realIp.trim();
        }
        return remoteAddr;
    }
}

