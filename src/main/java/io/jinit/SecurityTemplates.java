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

    static String jwtProperties(String p) { return JwtTemplates.jwtProperties(p); }
    static String jwtKeyRing(String p) { return JwtTemplates.jwtKeyRing(p); }
    static String jwtDecoder(String p) { return JwtTemplates.jwtDecoder(p); }
    static String jwtTokenService(String p) { return JwtTemplates.jwtTokenService(p); }
    static String jwtRotationTest(String p) { return JwtTemplates.jwtRotationTest(p); }

    static String rateLimitClassName(ProjectConfig c) { return RateLimitTemplates.rateLimitClassName(c); }
    static String inMemoryRateLimitFilter(String p) { return RateLimitTemplates.inMemoryRateLimitFilter(p); }
    static String rateLimitProperties(String p) { return RateLimitTemplates.rateLimitProperties(p); }
    static String rateLimitFilter(String p) { return RateLimitTemplates.rateLimitFilter(p); }
    static String disabledRateLimitFilter(String p) { return RateLimitTemplates.disabledRateLimitFilter(p); }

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

    static String securityStructureTest(String p, String filterClass, boolean redis, String architectureLiteral) {
        return SecurityStructureTemplates.securityStructureTest(p, filterClass, redis, architectureLiteral);
    }

}