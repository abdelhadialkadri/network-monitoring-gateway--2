package edu.netwatch.monitoring;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

/**
 * Buffers the response body just long enough for {@link ResponseTimeInterceptor#afterCompletion}
 * to add {@code X-Response-Time} before the HTTP response is committed.
 *
 * <p>Jackson flushes the response output stream while writing the {@code @ResponseBody}, which
 * commits the response before the MVC interceptor's {@code afterCompletion} callback runs. By
 * caching the body in memory and copying it to the real response after the filter chain returns,
 * the interceptor can still add the header. Monitoring-service responses are bounded JSON
 * payloads (history queries are capped), so buffering is small.
 */
public class ResponseCachingFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        ContentCachingResponseWrapper cachedResponse = new ContentCachingResponseWrapper(response);
        try {
            filterChain.doFilter(request, cachedResponse);
        } finally {
            cachedResponse.copyBodyToResponse();
        }
    }
}

