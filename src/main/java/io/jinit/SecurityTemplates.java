package io.jinit;

import io.jinit.domain.ProjectConfig;

/** Templates da baseline de segurança gerada pelo JInit. */
final class SecurityTemplates {
    private SecurityTemplates() {}

    static String securityConfig(String p, String filterClass) { return """
            package %s.config.security;

            import java.util.List;
            import org.springframework.beans.factory.annotation.Value;
            import org.springframework.context.annotation.Bean;
            import org.springframework.context.annotation.Configuration;
            import jakarta.servlet.http.HttpServletResponse;
            import org.springframework.boot.context.properties.EnableConfigurationProperties;
            import org.springframework.boot.web.servlet.FilterRegistrationBean;
            import org.springframework.security.config.Customizer;
            import org.springframework.security.config.annotation.web.builders.HttpSecurity;
            import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
            import org.springframework.security.config.http.SessionCreationPolicy;
            import org.springframework.security.crypto.password.PasswordEncoder;
            import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
            import org.springframework.security.oauth2.jwt.JwtDecoder;
            import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
            import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
            import org.springframework.security.web.SecurityFilterChain;
            import org.springframework.security.web.header.writers.StaticHeadersWriter;
            import org.springframework.web.cors.CorsConfiguration;
            import org.springframework.web.cors.CorsConfigurationSource;
            import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

            @Configuration
            @EnableMethodSecurity
            @EnableConfigurationProperties({JwtProperties.class, RateLimitProperties.class})
            public class SecurityConfig {
                @Bean
                JwtKeyRing jwtKeyRing(JwtProperties properties) { return new JwtKeyRing(properties); }

                @Bean
                JwtAuthenticationConverter jwtAuthenticationConverter() {
                    JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
                    authorities.setAuthoritiesClaimName("roles");
                    authorities.setAuthorityPrefix("");
                    JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
                    converter.setJwtGrantedAuthoritiesConverter(authorities);
                    return converter;
                }

                @Bean
                PasswordEncoder passwordEncoder(@Value("${security.passwords.bcrypt-strength:12}") int strength) {
                    if (strength < 10 || strength > 14) {
                        throw new IllegalStateException("BCRYPT_STRENGTH deve estar entre 10 e 14.");
                    }
                    return new BCryptPasswordEncoder(strength);
                }

                // The filter is inserted into Spring Security's chain below; prevent duplicate servlet registration.
                @Bean
                FilterRegistrationBean<%s> rateLimitFilterRegistration(%s filter) {
                    FilterRegistrationBean<%s> registration = new FilterRegistrationBean<>(filter);
                    registration.setEnabled(false);
                    return registration;
                }

                @Bean
                SecurityFilterChain securityFilterChain(HttpSecurity http, JwtDecoder jwtDecoder,
                                                        %s rateLimitFilter,
                                                        @Value("${security.cors.allowed-origins}") List<String> allowedOrigins) throws Exception {
                    http
                        // CSRF is disabled only because this starter is stateless and uses bearer tokens,
                        // never browser cookies for authentication. Re-enable CSRF for cookie-based auth.
                        .csrf(csrf -> csrf.disable())
                        .cors(cors -> cors.configurationSource(corsConfigurationSource(allowedOrigins)))
                        .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                        .headers(headers -> headers
                            .frameOptions(frame -> frame.deny())
                            .contentTypeOptions(Customizer.withDefaults())
                            .contentSecurityPolicy(csp -> csp.policyDirectives(
                                "default-src 'self'; object-src 'none'; base-uri 'self'; " +
                                "frame-ancestors 'none'; form-action 'self'; upgrade-insecure-requests"))
                            .addHeaderWriter(new StaticHeadersWriter("Referrer-Policy", "strict-origin-when-cross-origin"))
                            .addHeaderWriter(new StaticHeadersWriter("Permissions-Policy", "camera=(), microphone=(), geolocation=()"))
                            .httpStrictTransportSecurity(hsts -> hsts.includeSubDomains(true).maxAgeInSeconds(31536000))
                        )
                        .authorizeHttpRequests(auth -> auth
                            .requestMatchers("/actuator/health", "/api/public/**", "/api/auth/**").permitAll()
                            .requestMatchers("/api/admin/**").hasRole("ADMIN")
                            .anyRequest().authenticated())
                        .exceptionHandling(exceptions -> exceptions
                            .authenticationEntryPoint((request, response, exception) -> {
                                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                                response.setContentType("application/problem+json");
                                response.getWriter().write("{\\\"type\\\":\\\"about:blank\\\",\\\"title\\\":\\\"Unauthorized\\\",\\\"status\\\":401}");
                            })
                            .accessDeniedHandler((request, response, exception) -> {
                                response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                                response.setContentType("application/problem+json");
                                response.getWriter().write("{\\\"type\\\":\\\"about:blank\\\",\\\"title\\\":\\\"Forbidden\\\",\\\"status\\\":403}");
                            }))
                        .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> jwt
                            .decoder(jwtDecoder)
                            .jwtAuthenticationConverter(jwtAuthenticationConverter())))
                        .addFilterBefore(rateLimitFilter,
                            org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter.class);
                    return http.build();
                }

                @Bean
                CorsConfigurationSource corsConfigurationSource(
                        @Value("${security.cors.allowed-origins}") List<String> allowedOrigins) {
                    CorsConfiguration cors = new CorsConfiguration();
                    cors.setAllowedOrigins(allowedOrigins);
                    cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
                    cors.setAllowedHeaders(List.of("Authorization", "Content-Type", "X-Request-Id"));
                    cors.setExposedHeaders(List.of("Retry-After", "X-RateLimit-Limit", "X-RateLimit-Remaining"));
                    cors.setAllowCredentials(false);
                    cors.setMaxAge(3600L);
                    UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
                    source.registerCorsConfiguration("/**", cors);
                    return source;
                }
            }
            """.formatted(p, filterClass, filterClass, filterClass, filterClass); }

    static String jwtProperties(String p) { return """
            package %s.config.security;

            import java.time.Duration;
            import org.springframework.boot.context.properties.ConfigurationProperties;

            @ConfigurationProperties(prefix = "security.jwt")
            public record JwtProperties(
                    String issuer,
                    String audience,
                    String currentKid,
                    String currentSecret,
                    String previousKid,
                    String previousSecret,
                    Duration accessTokenTtl) { }
            """.formatted(p); }

    static String jwtKeyRing(String p) { return """
            package %s.config.security;

            import java.util.Base64;
            import javax.crypto.SecretKey;
            import javax.crypto.spec.SecretKeySpec;

            /** Holds the active signing key and one previous key during a safe rotation window. */
            public final class JwtKeyRing {
                private final JwtProperties properties;
                private final SecretKey currentKey;
                private final SecretKey previousKey;

                public JwtKeyRing(JwtProperties properties) {
                    this.properties = properties;
                    this.currentKey = decodeRequired(properties.currentSecret(), "JWT_CURRENT_SECRET");
                    this.previousKey = isBlank(properties.previousSecret())
                            ? null : decodeRequired(properties.previousSecret(), "JWT_PREVIOUS_SECRET");
                    if (isBlank(properties.currentKid())) throw new IllegalStateException("JWT_CURRENT_KID é obrigatório.");
                    if (properties.accessTokenTtl() == null || properties.accessTokenTtl().isZero()
                            || properties.accessTokenTtl().isNegative()
                            || properties.accessTokenTtl().compareTo(java.time.Duration.ofHours(1)) > 0) {
                        throw new IllegalStateException("JWT_ACCESS_TTL deve estar entre 1 segundo e 1 hora.");
                    }
                    if (isBlank(properties.issuer()) || isBlank(properties.audience())) {
                        throw new IllegalStateException("JWT_ISSUER e JWT_AUDIENCE são obrigatórios.");
                    }
                    if (previousKey != null && (isBlank(properties.previousKid()) ||
                            properties.currentKid().equals(properties.previousKid()))) {
                        throw new IllegalStateException("A chave anterior precisa de um KID diferente da chave actual.");
                    }
                }

                public SecretKey currentKey() { return currentKey; }
                public String currentKid() { return properties.currentKid(); }
                public String issuer() { return properties.issuer(); }
                public String audience() { return properties.audience(); }
                public java.time.Duration accessTokenTtl() { return properties.accessTokenTtl(); }

                public SecretKey findKey(String kid) {
                    if (properties.currentKid().equals(kid)) return currentKey;
                    if (previousKey != null && properties.previousKid().equals(kid)) return previousKey;
                    return null;
                }

                private static SecretKey decodeRequired(String encoded, String envName) {
                    if (isBlank(encoded)) throw new IllegalStateException(envName + " não está definida. Executa scripts/bootstrap-env.sh.");
                    try {
                        byte[] bytes = Base64.getDecoder().decode(encoded);
                        if (bytes.length < 64) throw new IllegalStateException(envName + " deve conter pelo menos 64 bytes aleatórios para HS512.");
                        return new SecretKeySpec(bytes, "HmacSHA512");
                    } catch (IllegalArgumentException ex) {
                        throw new IllegalStateException(envName + " não contém Base64 válido.", ex);
                    }
                }

                private static boolean isBlank(String value) { return value == null || value.isBlank(); }
            }
            """.formatted(p); }

    static String jwtDecoder(String p) { return """
            package %s.config.security;

            import com.nimbusds.jose.JWSAlgorithm;
            import com.nimbusds.jose.crypto.MACVerifier;
            import com.nimbusds.jwt.SignedJWT;
            import java.time.Instant;
            import java.util.Date;
            import java.util.List;
            import javax.crypto.SecretKey;
            import org.springframework.security.oauth2.jwt.Jwt;
            import org.springframework.security.oauth2.jwt.JwtDecoder;
            import org.springframework.security.oauth2.jwt.BadJwtException;
            import org.springframework.stereotype.Component;

            /** Verifies HS512 JWTs by KID and accepts the active + previous key during rotation. */
            @Component
            public final class RotatingJwtDecoder implements JwtDecoder {
                private final JwtKeyRing keyRing;

                public RotatingJwtDecoder(JwtKeyRing keyRing) { this.keyRing = keyRing; }

                @Override
                public Jwt decode(String token) {
                    try {
                        SignedJWT signed = SignedJWT.parse(token);
                        if (!JWSAlgorithm.HS512.equals(signed.getHeader().getAlgorithm())) {
                            throw new BadJwtException("Algoritmo JWT não permitido.");
                        }
                        String kid = signed.getHeader().getKeyID();
                        SecretKey key = keyRing.findKey(kid);
                        if (key == null) throw new BadJwtException("KID JWT desconhecido.");
                        if (!signed.verify(new MACVerifier(key.getEncoded()))) throw new BadJwtException("Assinatura JWT inválida.");

                        var claims = signed.getJWTClaimsSet();
                        Instant now = Instant.now();
                        Date expires = claims.getExpirationTime();
                        Date issued = claims.getIssueTime();
                        Date notBefore = claims.getNotBeforeTime();
                        if (expires == null || !expires.toInstant().isAfter(now)) throw new BadJwtException("Token expirado ou sem expiração.");
                        if (issued == null || issued.toInstant().isAfter(now.plusSeconds(60))) throw new BadJwtException("Data de emissão JWT inválida.");
                        if (expires.toInstant().isAfter(issued.toInstant().plus(keyRing.accessTokenTtl()).plusSeconds(60))) {
                            throw new BadJwtException("Tempo de vida JWT superior ao limite configurado.");
                        }
                        if (notBefore != null && notBefore.toInstant().isAfter(now)) throw new BadJwtException("Token ainda não é válido.");
                        if (!keyRing.issuer().equals(claims.getIssuer())) throw new BadJwtException("Issuer JWT inválido.");
                        List<String> audience = claims.getAudience();
                        if (audience == null || !audience.contains(keyRing.audience())) throw new BadJwtException("Audience JWT inválida.");
                        if (claims.getSubject() == null || claims.getSubject().isBlank()) throw new BadJwtException("Subject JWT inválido.");

                        return Jwt.withTokenValue(token)
                                .headers(headers -> {
                                    headers.put("alg", "HS512");
                                    headers.put("kid", kid);
                                    headers.put("typ", "JWT");
                                })
                                .claims(mapped -> mapped.putAll(claims.getClaims()))
                                .issuedAt(issued.toInstant())
                                .expiresAt(expires.toInstant())
                                .build();
                    } catch (BadJwtException ex) {
                        throw ex;
                    } catch (Exception ex) {
                        throw new BadJwtException("Bearer token inválido.", ex);
                    }
                }
            }
            """.formatted(p); }

    static String jwtTokenService(String p) { return """
            package %s.config.security;

            import com.nimbusds.jose.JOSEException;
            import com.nimbusds.jose.JOSEObjectType;
            import com.nimbusds.jose.JWSAlgorithm;
            import com.nimbusds.jose.JWSHeader;
            import com.nimbusds.jose.crypto.MACSigner;
            import com.nimbusds.jwt.JWTClaimsSet;
            import com.nimbusds.jwt.SignedJWT;
            import java.time.Instant;
            import java.util.Collection;
            import java.util.Date;
            import java.util.List;
            import java.util.UUID;
            import org.springframework.stereotype.Service;

            /** Call only after the user's credentials and account status have been verified. */
            @Service
            public class JwtTokenService {
                private final JwtKeyRing keyRing;
                public JwtTokenService(JwtKeyRing keyRing) { this.keyRing = keyRing; }

                public String issueForAuthenticatedUser(String subject, Collection<String> roles) {
                    if (subject == null || subject.isBlank()) throw new IllegalArgumentException("Subject obrigatório.");
                    Instant now = Instant.now();
                    Instant expires = now.plus(keyRing.accessTokenTtl());
                    List<String> safeRoles = roles == null ? List.of() : roles.stream()
                            .filter(value -> value != null && value.matches("ROLE_[A-Z0-9_]{1,64}"))
                            .distinct().toList();
                    JWTClaimsSet claims = new JWTClaimsSet.Builder()
                            .issuer(keyRing.issuer())
                            .audience(keyRing.audience())
                            .subject(subject)
                            .jwtID(UUID.randomUUID().toString())
                            .issueTime(Date.from(now))
                            .notBeforeTime(Date.from(now))
                            .expirationTime(Date.from(expires))
                            .claim("roles", safeRoles)
                            .build();
                    SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.HS512)
                            .keyID(keyRing.currentKid()).type(JOSEObjectType.JWT).build(), claims);
                    try {
                        jwt.sign(new MACSigner(keyRing.currentKey().getEncoded()));
                        return jwt.serialize();
                    } catch (JOSEException ex) {
                        throw new IllegalStateException("Não foi possível assinar o JWT.", ex);
                    }
                }
            }
            """.formatted(p); }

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

    static String exceptionHandler(ProjectConfig c) { return """
            package %s.common.exception;

            import java.util.LinkedHashMap;
            import java.util.Map;
            import org.slf4j.Logger;
            import org.slf4j.LoggerFactory;
            import org.springframework.http.HttpStatus;
            import org.springframework.http.ProblemDetail;
            import org.springframework.http.ResponseEntity;
            import org.springframework.http.converter.HttpMessageNotReadableException;
            import org.springframework.web.bind.MethodArgumentNotValidException;
            import org.springframework.web.bind.annotation.ExceptionHandler;
            import org.springframework.web.bind.annotation.RestControllerAdvice;

            @RestControllerAdvice
            public class GlobalExceptionHandler {
                private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

                @ExceptionHandler(MethodArgumentNotValidException.class)
                public ResponseEntity<ProblemDetail> handleValidation(MethodArgumentNotValidException ex) {
                    ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
                    problem.setTitle("Validation failed");
                    Map<String, String> errors = new LinkedHashMap<>();
                    ex.getBindingResult().getFieldErrors().forEach(error ->
                            errors.putIfAbsent(error.getField(), error.getDefaultMessage() == null ? "Invalid value" : error.getDefaultMessage()));
                    problem.setProperty("errors", errors);
                    return ResponseEntity.badRequest().body(problem);
                }

                @ExceptionHandler(HttpMessageNotReadableException.class)
                public ResponseEntity<ProblemDetail> handleUnreadable(HttpMessageNotReadableException ex) {
                    ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
                    problem.setTitle("invalid_request");
                    problem.setDetail("%s");
                    return ResponseEntity.badRequest().body(problem);
                }

                @ExceptionHandler(Exception.class)
                public ResponseEntity<ProblemDetail> handleUnexpected(Exception ex) {
                    // Log only the exception type here; never expose stack traces or SQL details to clients.
                    log.error("Unhandled application exception type={}", ex.getClass().getName());
                    ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.INTERNAL_SERVER_ERROR);
                    problem.setTitle("Internal server error");
                    problem.setDetail("%s");
                    return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(problem);
                }
            }
            """.formatted(c.packageName(),
            c.projectLanguage().equalsIgnoreCase("en")
                    ? "The request body is malformed or contains unsupported fields."
                    : "O corpo do pedido está malformado ou contém campos não suportados.",
            c.projectLanguage().equalsIgnoreCase("en")
                    ? "An unexpected error occurred. Use the request identifier in the logs for investigation."
                    : "Ocorreu um erro inesperado. Usa o identificador do pedido nos logs para investigação."); }

    static String publicController(String p) { return """
            package %s.modules.system;

            import java.util.Map;
            import org.springframework.web.bind.annotation.GetMapping;
            import org.springframework.web.bind.annotation.RestController;
            import org.springframework.web.bind.annotation.RequestMapping;

            @RestController
            @RequestMapping("/api/public")
            public class PublicController {
                @GetMapping("/ping")
                public Map<String, String> ping() { return Map.of("status", "ok", "scope", "public"); }
            }
            """.formatted(p); }

    static String privateController(String p) { return """
            package %s.modules.system;

            import %s.modules.system.dto.ExampleRequest;
            import jakarta.validation.Valid;
            import java.util.Map;
            import org.springframework.web.bind.annotation.GetMapping;
            import org.springframework.web.bind.annotation.PostMapping;
            import org.springframework.web.bind.annotation.RequestBody;
            import org.springframework.web.bind.annotation.RestController;
            import org.springframework.web.bind.annotation.RequestMapping;

            @RestController
            @RequestMapping("/api/private")
            public class PrivateController {
                @GetMapping("/ping")
                public Map<String, String> ping() { return Map.of("status", "ok", "scope", "authenticated"); }

                @PostMapping("/validate")
                public Map<String, Object> validate(@Valid @RequestBody ExampleRequest request) {
                    // Do not echo untrusted input as HTML. This endpoint only acknowledges valid input.
                    return Map.of("valid", true);
                }
            }
            """.formatted(p, p); }

    static String exampleRequest(String p) { return """
            package %s.modules.system.dto;

            import jakarta.validation.constraints.NotBlank;
            import jakarta.validation.constraints.Pattern;
            import jakarta.validation.constraints.Size;

            public record ExampleRequest(
                    @NotBlank(message = "name is required")
                    @Size(max = 80, message = "name must not exceed 80 characters")
                    @Pattern(regexp = "^[\\\\p{L}\\\\p{N} ._' -]+$", message = "name contains unsupported characters")
                    String name) { }
            """.formatted(p); }

    static String jwtRotationTest(String p) { return """
            package %s.config.security;

            import static org.junit.jupiter.api.Assertions.assertEquals;
            import static org.junit.jupiter.api.Assertions.assertNotNull;
            import java.time.Duration;
            import java.util.Base64;
            import java.util.List;
            import org.junit.jupiter.api.Test;

            class JwtKeyRotationTest {
                @Test
                void previousKeyRemainsValidDuringRotationAndNewTokensUseCurrentKey() {
                    byte[] oldBytes = new byte[64];
                    byte[] nextBytes = new byte[64];
                    new java.security.SecureRandom().nextBytes(oldBytes);
                    new java.security.SecureRandom().nextBytes(nextBytes);
                    String oldSecret = Base64.getEncoder().encodeToString(oldBytes);
                    String newSecret = Base64.getEncoder().encodeToString(nextBytes);

                    JwtKeyRing oldRing = new JwtKeyRing(new JwtProperties("https://issuer.example", "api", "key-1",
                            oldSecret, "", "", Duration.ofMinutes(15)));
                    String tokenFromOldKey = new JwtTokenService(oldRing).issueForAuthenticatedUser("user-123", List.of("read"));

                    JwtKeyRing rotatedRing = new JwtKeyRing(new JwtProperties("https://issuer.example", "api", "key-2",
                            newSecret, "key-1", oldSecret, Duration.ofMinutes(15)));
                    RotatingJwtDecoder decoder = new RotatingJwtDecoder(rotatedRing);
                    assertEquals("user-123", decoder.decode(tokenFromOldKey).getSubject());

                    String tokenFromNewKey = new JwtTokenService(rotatedRing).issueForAuthenticatedUser("user-456", List.of("write"));
                    assertNotNull(decoder.decode(tokenFromNewKey));
                    assertEquals("user-456", decoder.decode(tokenFromNewKey).getSubject());
                }
            }
            """.formatted(p); }

    static String securityStructureTest(String p, String filterClass, boolean redis, String architectureLiteral) { return """
            package %s.architecture;

            import static org.junit.jupiter.api.Assertions.assertFalse;
            import static org.junit.jupiter.api.Assertions.assertTrue;
            import java.io.IOException;
            import java.nio.file.Files;
            import java.nio.file.Path;
            import java.util.List;
            import org.junit.jupiter.api.Test;

            /**
             * Guardrail against accidental deletion or bypass of the generated baseline.
             * This is intentionally a source-structure test, not a substitute for security review.
             */
            class SecurityBaselineStructureTest {
                private static final Path MAIN = Path.of("src/main/java");
                private static final boolean REDIS = %s;
                private static final String ARCHITECTURE = %s;

                @Test
                void mandatorySecurityComponentsMustRemainPresent() throws IOException {
                    List<String> required = List.of(
                            "SecurityConfig.java", "JwtProperties.java", "JwtKeyRing.java",
                            "RotatingJwtDecoder.java", "JwtTokenService.java", "GlobalExceptionHandler.java",
                            "%s.java");
                    List<String> files;
                    try (var paths = Files.walk(MAIN)) {
                        files = paths.filter(Files::isRegularFile)
                                .map(path -> path.getFileName().toString()).toList();
                    }
                    required.forEach(name -> assertTrue(files.contains(name), "Missing baseline component: " + name));
                    assertTrue(files.contains(architectureFile(ARCHITECTURE)), "Missing architecture component: " + ARCHITECTURE);

                    String securityConfig = readSource("SecurityConfig.java");
                    assertTrue(securityConfig.contains("anyRequest().authenticated()"), "Default route policy must require authentication");
                    assertTrue(securityConfig.contains("oauth2ResourceServer"), "JWT resource server must remain enabled");
                    assertTrue(securityConfig.contains("contentSecurityPolicy"), "CSP header must remain configured");
                    assertTrue(securityConfig.contains("cors("), "CORS policy must remain configured");
                }

                @Test
                void rateLimitMustRemainWiredWhenEnabled() throws IOException {
                    String manifest = Files.readString(Path.of("jinit-manifest.json"));
                    if (manifest.contains("\\\"rateLimit\\\": true")) {
                        String source = readSource("%s.java");
                        if (REDIS) assertTrue(source.contains("redis.execute"), "Redis Lua rate limiter must remain active");
                        else assertTrue(source.contains("ConcurrentHashMap"), "In-memory rate limiter must remain active");
                        assertTrue(source.contains("request.getRemoteAddr()"), "IP must come from the socket peer by default");
                        assertTrue(source.contains("Retry-After"), "Rate-limit response must expose Retry-After");
                    }
                }

                @Test
                void controllersMustNotDependDirectlyOnRepositories() throws IOException {
                    try (var paths = Files.walk(MAIN)) {
                        for (Path path : paths.filter(Files::isRegularFile)
                                .filter(file -> file.getFileName().toString().endsWith("Controller.java")).toList()) {
                            String source = Files.readString(path);
                            assertFalse(source.contains(".repository."), path + " must not import repositories directly");
                            assertFalse(source.contains("extends JpaRepository"), path + " must not implement a repository");
                        }
                    }
                }

                @Test
                void localSecretsMustBeGitIgnored() throws IOException {
                    String ignore = Files.readString(Path.of(".gitignore"));
                    assertTrue(ignore.lines().anyMatch(line -> line.trim().equals(".env")), ".env must remain git-ignored");
                }

                static String architectureFile(String architecture) {
                    return switch (architecture) {
                        case "hexagonal" -> "HealthService.java";
                        case "clean" -> "HealthUseCase.java";
                        case "modular" -> "AuthenticationFacade.java";
                        default -> "SystemService.java";
                    };
                }

                static String readSource(String fileName) throws IOException {
                    try (var paths = Files.walk(MAIN)) {
                        Path match = paths.filter(Files::isRegularFile)
                                .filter(path -> path.getFileName().toString().equals(fileName))
                                .findFirst().orElseThrow(() -> new AssertionError("Missing " + fileName));
                        return Files.readString(match);
                    }
                }
            }
            """.formatted(p, redis, architectureLiteral, filterClass, filterClass); }
}
