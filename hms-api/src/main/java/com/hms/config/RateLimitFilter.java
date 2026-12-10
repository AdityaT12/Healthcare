package com.hms.config;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Fixed-window rate limiter per client IP, with no third-party library.
 * Adds X-RateLimit-* headers and returns RFC 9457 problem JSON with 429 when the limit is hit.
 * For a cluster, replace the in-memory map with a shared store (for example Redis).
 */
public class RateLimitFilter extends OncePerRequestFilter {

    private final AppProperties.RateLimit config;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    public RateLimitFilter(AppProperties.RateLimit config) {
        this.config = config;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!config.enabled()) {
            chain.doFilter(request, response);
            return;
        }
        long now = System.currentTimeMillis();
        long windowMillis = config.window().toMillis();
        if (windows.size() > 10_000) { // keep memory bounded
            windows.values().removeIf(w -> now - w.start >= windowMillis);
        }
        Window window = windows.compute(request.getRemoteAddr(),
            (ip, w) -> (w == null || now - w.start >= windowMillis) ? new Window(now) : w);
        int used = window.count.incrementAndGet();
        int remaining = Math.max(0, config.requestsPerWindow() - used);
        long resetSeconds = Math.max(0, (window.start + windowMillis - now) / 1000);

        response.setHeader("X-RateLimit-Limit", String.valueOf(config.requestsPerWindow()));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(remaining));
        response.setHeader("X-RateLimit-Reset", String.valueOf(resetSeconds));

        if (used > config.requestsPerWindow()) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setHeader("Retry-After", String.valueOf(resetSeconds));
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            response.getWriter().write("""
                {"type":"about:blank","title":"Too Many Requests","status":429,"detail":"Rate limit exceeded. Try again later."}""");
            return;
        }
        chain.doFilter(request, response);
    }

    private static final class Window {
        final long start;
        final AtomicInteger count = new AtomicInteger();

        Window(long start) {
            this.start = start;
        }
    }
}
