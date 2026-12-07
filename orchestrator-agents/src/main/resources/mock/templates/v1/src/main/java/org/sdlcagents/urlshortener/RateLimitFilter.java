// MOCK TEMPLATE: written by the mock model of the agentic SDLC demo, not by an LLM.
package org.sdlcagents.urlshortener;

import java.io.IOException;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.server.PathContainer;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

/** Fixed one-minute window per client address for link creation. Per instance, held in memory only. */
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    /** Matched the way routing matches, so encoded or ";x" variants of the path are limited too. */
    private static final PathPattern CREATE = PathPatternParser.defaultInstance.parse("/api/v1/links");

    private final int perMinute;
    private final Clock clock;
    private final Map<String, Integer> counts = new HashMap<>();
    private long window;

    public RateLimitFilter(@Value("${shortener.rate-limit-per-minute:60}") int perMinute, Clock clock) {
        this.perMinute = perMinute;
        this.clock = clock;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        boolean creating = "POST".equals(request.getMethod())
                && CREATE.matches(PathContainer.parsePath(
                        request.getRequestURI().substring(request.getContextPath().length())));
        if (creating && !allow(request.getRemoteAddr(), clock.millis())) {
            response.setStatus(429);
            response.setHeader("Retry-After", "60");
            response.setContentType("application/json");
            response.getWriter().write("{\"error\":{\"code\":\"rate_limited\",\"message\":\"too many requests\"}}");
            return;
        }
        chain.doFilter(request, response);
    }

    synchronized boolean allow(String client, long now) {
        long current = now / 60_000;
        if (current != window) {
            window = current;
            counts.clear();
        }
        int used = 0;
        if (counts.containsKey(client)) {
            used = counts.get(client);
        }
        if (used >= perMinute) {
            return false;
        }
        counts.put(client, used + 1);
        return true;
    }
}
