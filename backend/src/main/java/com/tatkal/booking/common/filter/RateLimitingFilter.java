package com.tatkal.booking.common.filter;

import com.tatkal.booking.common.utils.JwtUtil;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.redisson.api.RRateLimiter;
import org.redisson.api.RateIntervalUnit;
import org.redisson.api.RateType;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Token Bucket rate limiter backed by Redisson's distributed {@link RRateLimiter}.
 *
 * <p>Identity = JWT subject when a valid bearer token is present, otherwise client IP.
 * Buckets are per-identity, so one misbehaving client never starves others.
 * Configured to {@code app.rate-limit.requests-per-second} (default 5 req/sec, blueprint Day 9).</p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RateLimitingFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RateLimitingFilter.class);

    private final RedissonClient redisson;
    private final JwtUtil jwtUtil;

    @Value("${app.rate-limit.requests-per-second}")
    private int requestsPerSecond;

    public RateLimitingFilter(RedissonClient redisson, JwtUtil jwtUtil) {
        this.redisson = redisson;
        this.jwtUtil = jwtUtil;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String identity = resolveIdentity(request);
        try {
            RRateLimiter limiter = redisson.getRateLimiter("ratelimit:" + identity);
            // no-op if the bucket already exists; sets the refill rate on first use
            limiter.trySetRate(RateType.OVERALL, requestsPerSecond, 1, RateIntervalUnit.SECONDS);
            limiter.expire(java.time.Duration.ofMinutes(2));

            if (!limiter.tryAcquire()) {
                response.setStatus(429);
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                response.getWriter().write(
                        "{\"status\":429,\"error\":\"Too Many Requests\",\"message\":\"Rate limit exceeded ("
                                + requestsPerSecond + " req/sec). Retry shortly.\"}");
                return;
            }
        } catch (JwtException | IllegalArgumentException ex) {
            // limiter misconfiguration should never take the API down - fail open
            log.warn("Rate limiter unavailable for {}: {}", identity, ex.getMessage());
        }

        filterChain.doFilter(request, response);
    }

    private String resolveIdentity(HttpServletRequest request) {
        String token = null;
        if (request.getCookies() != null) {
            for (jakarta.servlet.http.Cookie c : request.getCookies()) {
                if ("tatkal_token".equals(c.getName())) { token = c.getValue(); break; }
            }
        }
        if (token == null) {
            String header = request.getHeader("Authorization");
            if (header != null && header.startsWith("Bearer ")) token = header.substring(7);
        }
        if (token != null) {
            try {
                if (jwtUtil.isValid(token)) {
                    return "user:" + jwtUtil.extractEmail(token);
                }
            } catch (JwtException ignored) {
                // fall through to IP identity
            }
        }
        // Resolve the real client IP behind a load balancer / proxy.
        String ip = request.getRemoteAddr();
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            ip = forwarded.split(",")[0].trim();
        } else {
            String realIp = request.getHeader("X-Real-IP");
            if (realIp != null && !realIp.isBlank()) ip = realIp.trim();
        }
        // Basic sanitization: drop anything that isn't a plausible IP-ish token.
        if (ip == null || ip.isBlank() || ip.length() > 64) ip = request.getRemoteAddr();
        return "ip:" + ip;
    }
}
