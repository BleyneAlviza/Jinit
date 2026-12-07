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
            import java.util.concurrent.ConcurrentHashMap;
            import org.springframework.http.MediaType;
            import org.springframework.stereotype.Component;
            import org.springframework.web.filter.OncePerRequestFilter;

            /**
             * Development-only fixed-window limiter. It is local to one JVM and is not distributed.
             * Do not use it for horizontally scaled production applications.
             */
            @Component
            public class InMemoryRateLimitFilter extends OncePerRequestFilter {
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
                    String ip = request.getRemoteAddr();
                    long now = System.currentTimeMillis();
                    Window state = windows.compute(ip, (key, current) -> {
                        Window value = current == null || current.resetAt <= now
                                ? new Window(0, now + properties.window().toMillis())
                                : current;
                        if (value.bannedUntil > now) return value;
                        value.count++;
                        if (value.count > properties.maxRequests()) {
                            value.bannedUntil = now + properties.banDuration().toMillis();
                        }
                        return value;
                    });
                    if (windows.size() > 10_000) {
                        windows.entrySet().removeIf(entry -> entry.getValue().resetAt <= now
                                && entry.getValue().bannedUntil <= now);
                    }
                    response.setHeader("X-RateLimit-Limit", Long.toString(properties.maxRequests()));
                    if (state.bannedUntil > now) {
                        response.setStatus(429);
                        response.setHeader("Retry-After", Long.toString(Math.max(1, properties.banDuration().toSeconds())));
                        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
                        response.getWriter().write("{\\\"type\\\":\\\"about:blank\\\",\\\"title\\\":\\\"Too Many Requests\\\",\\\"status\\\":429,\\\"detail\\\":\\\"IP temporariamente bloqueado por excesso de pedidos.\\\"}");
                        return;
                    }
                    response.setHeader("X-RateLimit-Remaining",
                            Long.toString(Math.max(0, properties.maxRequests() - state.count)));
                    chain.doFilter(request, response);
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
                    String ip = request.getRemoteAddr();
                    String fingerprint = sha256(ip == null ? "unknown" : ip);
                    String rateKey = "jinit:rate:{" + fingerprint + "}";
                    String banKey = "jinit:block:{" + fingerprint + "}";
                    try {
                        Long remaining = redis.execute(SCRIPT, List.of(rateKey, banKey),
                                Long.toString(properties.maxRequests()),
                                Long.toString(properties.window().toMillis()),
                                Long.toString(properties.banDuration().toMillis()));
                        if (remaining == null) throw new IllegalStateException("Redis não devolveu resultado do rate limit.");
                        response.setHeader("X-RateLimit-Limit", Long.toString(properties.maxRequests()));
                        if (remaining < 0) {
                            response.setStatus(429);
                            response.setHeader("Retry-After", Long.toString(Math.max(1, properties.banDuration().toSeconds())));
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
