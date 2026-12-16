package io.jinit;

import io.jinit.domain.ProjectConfig;

/** Templates dos limitadores de pedidos e bloqueio temporário por IP. */
final class RateLimitTemplates {
    private RateLimitTemplates() {}

    static String rateLimitClassName(ProjectConfig c) {
        if (c == null) return "RateLimitFilter";
        if (c.usesRedis()) return "RedisRateLimitFilter";
        if (c.usesInMemoryRateLimit()) return "InMemoryRateLimitFilter";
        return "DisabledRateLimitFilter";
    }

    static String inMemoryRateLimitFilter(String p) { return """
            package %s.config.security;

            import jakarta.servlet.FilterChain;
            import jakarta.servlet.ServletException;
            import jakarta.servlet.http.HttpServletRequest;
            import jakarta.servlet.http.HttpServletResponse;
            import java.io.IOException;
            import java.time.Duration;
            import java.util.concurrent.ConcurrentHashMap;
            import org.slf4j.Logger;
            import org.slf4j.LoggerFactory;
            import org.springframework.http.MediaType;
            import org.springframework.stereotype.Component;
            import org.springframework.web.filter.OncePerRequestFilter;

            /**
             * Development-only fixed-window limiter. It is local to one JVM and is not distributed.
             * Do not use it for horizontally scaled production applications.
             */
            @Component
            public class InMemoryRateLimitFilter extends OncePerRequestFilter {
                private static final Logger log = LoggerFactory.getLogger(InMemoryRateLimitFilter.class);
                private static final long LOGIN_MAX_REQUESTS = 10;
                private static final Duration LOGIN_WINDOW = Duration.ofMinutes(5);
                private static final Duration LOGIN_BAN_DURATION = Duration.ofMinutes(15);
                private final RateLimitProperties properties;
                private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

                public InMemoryRateLimitFilter(RateLimitProperties properties) {
                    this.properties = properties;
                    if (properties.maxRequests() < 1 || properties.maxRequests() > 1_000_000
                            || properties.window() == null || properties.window().toMillis() < 1
                            || properties.banDuration() == null || properties.banDuration().toMillis() < 1) {
                        throw new IllegalStateException("Configuração de rate limit inválida.");
                    }
                }

                @Override
                protected boolean shouldNotFilter(HttpServletRequest request) {
                    return !properties.enabled() || "OPTIONS".equalsIgnoreCase(request.getMethod())
                            || request.getRequestURI().equals("/actuator/health")
                            || request.getRequestURI().startsWith("/actuator/health/");
                }

                @Override
                protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                                FilterChain chain) throws ServletException, IOException {
                    boolean loginRequest = isLoginRequest(request);
                    String ip = request.getRemoteAddr() == null ? "unknown" : request.getRemoteAddr();
                    String scope = loginRequest ? "LOGIN" : "GLOBAL";
                    String key = loginRequest ? ip + ":login" : ip;
                    long maxRequests = loginRequest ? LOGIN_MAX_REQUESTS : properties.maxRequests();
                    long windowMillis = loginRequest ? LOGIN_WINDOW.toMillis() : properties.window().toMillis();
                    long banMillis = loginRequest ? LOGIN_BAN_DURATION.toMillis() : properties.banDuration().toMillis();
                    long now = System.currentTimeMillis();
                    Window state = windows.compute(key, (ignored, current) -> {
                        Window value = current == null || (current.resetAt <= now && current.bannedUntil <= now)
                                ? new Window(0, now + windowMillis)
                                : current;
                        if (value.bannedUntil > now) return value;
                        value.count++;
                        if (value.count > maxRequests) value.bannedUntil = now + banMillis;
                        return value;
                    });
                    if (windows.size() > 10_000) {
                        windows.entrySet().removeIf(entry -> entry.getValue().resetAt <= now
                                && entry.getValue().bannedUntil <= now);
                    }
                    response.setHeader("X-RateLimit-Limit", Long.toString(maxRequests));
                    if (state.bannedUntil > now) {
                        log.warn("event=RATE_LIMIT outcome=BLOCKED scope={}", scope);
                        response.setStatus(429);
                        response.setHeader("Retry-After", Long.toString(Math.max(1, (state.bannedUntil - now + 999) / 1000)));
                        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
                        response.getWriter().write("{\\\"type\\\":\\\"about:blank\\\",\\\"title\\\":\\\"Too Many Requests\\\",\\\"status\\\":429,\\\"detail\\\":\\\"IP temporariamente bloqueado por excesso de pedidos.\\\"}");
                        return;
                    }
                    response.setHeader("X-RateLimit-Remaining",
                            Long.toString(Math.max(0, maxRequests - state.count)));
                    chain.doFilter(request, response);
                }

                private static boolean isLoginRequest(HttpServletRequest request) {
                    return "POST".equalsIgnoreCase(request.getMethod())
                            && "/api/auth/login".equals(request.getRequestURI());
                }

                private static final class Window {
                    private long count;
                    private final long resetAt;
                    private long bannedUntil;

                    private Window(long count, long resetAt) {
                        this.count = count;
                        this.resetAt = resetAt;
                    }
                }
            }
            """.formatted(p); }

    static String rateLimitProperties(String p) { return """
            package %s.config.security;

            import java.time.Duration;
            import org.springframework.boot.context.properties.ConfigurationProperties;

            @ConfigurationProperties(prefix = "security.rate-limit")
            public record RateLimitProperties(boolean enabled, long maxRequests, Duration window,
                                              Duration banDuration, boolean failOpen) { }
            """.formatted(p); }

    static String rateLimitFilter(String p) { return """
            package %s.config.security;

            import java.nio.charset.StandardCharsets;
            import java.security.MessageDigest;
            import java.util.HexFormat;
            import java.util.List;
            import java.time.Duration;
            import java.util.concurrent.TimeUnit;
            import org.slf4j.Logger;
            import org.slf4j.LoggerFactory;
            import org.springframework.data.redis.core.StringRedisTemplate;
            import org.springframework.data.redis.core.script.DefaultRedisScript;
            import org.springframework.http.MediaType;
            import org.springframework.stereotype.Component;
            import org.springframework.web.filter.OncePerRequestFilter;
            import jakarta.servlet.FilterChain;
            import jakarta.servlet.ServletException;
            import jakarta.servlet.http.HttpServletRequest;
            import jakarta.servlet.http.HttpServletResponse;
            import java.io.IOException;

            /** Fixed-window limiter. Redis Lua makes counter + expiry + temporary ban atomic. */
            @Component
            public class RedisRateLimitFilter extends OncePerRequestFilter {
                private static final Logger log = LoggerFactory.getLogger(RedisRateLimitFilter.class);
                private static final long LOGIN_MAX_REQUESTS = 10;
                private static final Duration LOGIN_WINDOW = Duration.ofMinutes(5);
                private static final Duration LOGIN_BAN_DURATION = Duration.ofMinutes(15);
                private static final DefaultRedisScript<Long> SCRIPT = new DefaultRedisScript<>(
                    "if redis.call('EXISTS', KEYS[2]) == 1 then return -1 end\\n" +
                    "local n = redis.call('INCR', KEYS[1])\\n" +
                    "if n == 1 then redis.call('PEXPIRE', KEYS[1], ARGV[2]) end\\n" +
                    "if n > tonumber(ARGV[1]) then\\n" +
                    "  redis.call('SET', KEYS[2], '1', 'PX', ARGV[3])\\n" +
                    "  return -1\\n" +
                    "end\\n" +
                    "return tonumber(ARGV[1]) - n\\n", Long.class);

                private final StringRedisTemplate redis;
                private final RateLimitProperties properties;
                public RedisRateLimitFilter(StringRedisTemplate redis, RateLimitProperties properties) {
                    this.redis = redis;
                    this.properties = properties;
                    if (properties.enabled()) {
                        try {
                            if (properties.maxRequests() < 1 || properties.maxRequests() > 1_000_000
                                    || properties.window() == null || properties.window().toMillis() < 1
                                    || properties.window().compareTo(java.time.Duration.ofDays(1)) > 0
                                    || properties.banDuration() == null || properties.banDuration().toMillis() < 1
                                    || properties.banDuration().compareTo(java.time.Duration.ofDays(30)) > 0) {
                                throw new IllegalStateException("Rate limit inválido: máximo 1.000.000 pedidos, janela até 1 dia e bloqueio até 30 dias.");
                            }
                        } catch (ArithmeticException ex) {
                            throw new IllegalStateException("A duração do rate limit excede os limites suportados.", ex);
                        }
                    }
                }

                @Override
                protected boolean shouldNotFilter(HttpServletRequest request) {
                    return !properties.enabled() || "OPTIONS".equalsIgnoreCase(request.getMethod())
                            || request.getRequestURI().equals("/actuator/health")
                            || request.getRequestURI().startsWith("/actuator/health/");
                }

                @Override
                protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                                FilterChain chain) throws ServletException, IOException {
                    // Deliberately use the TCP peer address. Do not trust X-Forwarded-For unless a
                    // trusted reverse-proxy configuration is explicitly installed.
                    boolean loginRequest = "POST".equalsIgnoreCase(request.getMethod())
                            && "/api/auth/login".equals(request.getRequestURI());
                    String scope = loginRequest ? "LOGIN" : "GLOBAL";
                    String ip = request.getRemoteAddr();
                    String fingerprint = sha256((loginRequest ? "login:" : "global:")
                            + (ip == null ? "unknown" : ip));
                    String rateKey = "jinit:rate:{" + fingerprint + "}";
                    String banKey = "jinit:block:{" + fingerprint + "}";
                    long maxRequests = loginRequest ? LOGIN_MAX_REQUESTS : properties.maxRequests();
                    long windowMillis = loginRequest ? LOGIN_WINDOW.toMillis() : properties.window().toMillis();
                    long banMillis = loginRequest ? LOGIN_BAN_DURATION.toMillis() : properties.banDuration().toMillis();
                    try {
                        Long remaining = redis.execute(SCRIPT, List.of(rateKey, banKey),
                                Long.toString(maxRequests),
                                Long.toString(windowMillis),
                                Long.toString(banMillis));
                        if (remaining == null) throw new IllegalStateException("Redis não devolveu resultado do rate limit.");
                        response.setHeader("X-RateLimit-Limit", Long.toString(maxRequests));
                        if (remaining < 0) {
                            log.warn("event=RATE_LIMIT outcome=BLOCKED scope={}", scope);
                            response.setStatus(429);
                            Long retryAfter = redis.getExpire(banKey, TimeUnit.SECONDS);
                            if (retryAfter == null || retryAfter < 1) retryAfter = Math.max(1, Duration.ofMillis(banMillis).toSeconds());
                            response.setHeader("Retry-After", Long.toString(retryAfter));
                            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
                            response.getWriter().write("{\\\"type\\\":\\\"about:blank\\\",\\\"title\\\":\\\"Too Many Requests\\\",\\\"status\\\":429,\\\"detail\\\":\\\"IP temporariamente bloqueado por excesso de pedidos.\\\"}");
                            return;
                        }
                        response.setHeader("X-RateLimit-Remaining", Long.toString(remaining));
                    } catch (Exception ex) {
                        log.error("Falha no serviço Redis de rate limiting.", ex);
                        if (properties.failOpen()) {
                            chain.doFilter(request, response);
                        } else {
                            response.setStatus(503);
                            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
                            response.getWriter().write("{\\\"type\\\":\\\"about:blank\\\",\\\"title\\\":\\\"Service Unavailable\\\",\\\"status\\\":503,\\\"detail\\\":\\\"Serviço de protecção temporariamente indisponível.\\\"}");
                        }
                        return;
                    }
                    chain.doFilter(request, response);
                }

                static String sha256(String value) {
                    try {
                        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
                    } catch (Exception ex) { throw new IllegalStateException("SHA-256 indisponível.", ex); }
                }
            }
            """.formatted(p); }

    static String disabledRateLimitFilter(String p) { return """
            package %s.config.security;

            import jakarta.servlet.FilterChain;
            import jakarta.servlet.ServletException;
            import jakarta.servlet.http.HttpServletRequest;
            import jakarta.servlet.http.HttpServletResponse;
            import java.io.IOException;
            import org.springframework.stereotype.Component;
            import org.springframework.web.filter.OncePerRequestFilter;

            /** No-op implementation used only when the user explicitly disables rate limiting. */
            @Component
            public class DisabledRateLimitFilter extends OncePerRequestFilter {
                @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                                         FilterChain chain) throws ServletException, IOException {
                    chain.doFilter(request, response);
                }
            }
            """.formatted(p); }
}
