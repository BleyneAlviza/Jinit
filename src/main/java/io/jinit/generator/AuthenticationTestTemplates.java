package io.jinit.generator;

import io.jinit.generator.AuthenticationGenerator.Layout;

import io.jinit.domain.ProjectConfig;

/** Templates de geração de documentação e testes de autenticação. */
final class AuthenticationTestTemplates {
    private AuthenticationTestTemplates() {}

    static String generatedAuthenticationDocs(ProjectConfig config) {
        String registration = config.publicRegistration() ? (config.projectLanguage().equals("en") ? "enabled" : "activa")
                : (config.projectLanguage().equals("en") ? "disabled; ROLE_ADMIN required" : "desactivada; exige ROLE_ADMIN");
        if (config.projectLanguage().equals("en")) return """
                # JInit-generated authentication

                This application includes local JWT authentication.

                ## Endpoints

                | Method | Endpoint | Access |
                |---|---|---|
                | POST | `/api/auth/register` | Public registration: %s |
                | POST | `/api/auth/login` | Public |
                | POST | `/api/auth/refresh` | Public, valid refresh token required |
                | POST | `/api/auth/logout` | Authenticated user |
                | GET | `/api/auth/me` | Authenticated user |
                | GET | `/api/admin/ping` | `ROLE_ADMIN` |

                ## Login rate limiting

                POST /api/auth/login allows 10 requests per client IP in 5 minutes. Further requests receive HTTP 429
                for 15 minutes, and Retry-After reports the remaining block time. This quota counts all login requests,
                not only failed credentials. Development uses in-memory per-instance state; Redis-backed profiles
                use shared atomic state.

                ## Creating the first administrator

                Bootstrap is disabled by default. For the first startup, temporarily configure:

                ```bash
                BOOTSTRAP_ADMIN_ENABLED=true
                BOOTSTRAP_ADMIN_USERNAME=admin
                BOOTSTRAP_ADMIN_EMAIL=admin@example.com
                BOOTSTRAP_ADMIN_PASSWORD=<a unique password of at least 16 characters>
                ```

                After confirming `ADMIN_BOOTSTRAP outcome=CREATED`, disable bootstrap and remove the password
                from the environment. Never store these values in Git or logs. An existing administrator is
                not recreated. A normal account is never promoted automatically.

                ## Tokens

                Access tokens are HS512 JWTs with a `roles` claim. Refresh tokens are opaque random values
                stored only as SHA-256 hashes. Refresh rotates the previous token; reuse revokes the family.
                Concurrent rotation is serialized while the token record is locked.

                Disabling an account blocks new logins and revokes refresh tokens. Previously issued access
                tokens remain valid until expiry; this starter does not maintain an access-token denylist.

                Login identifier: `%s`; password encoder: `%s`.
                Public registration is a generation-time policy.

                ## Not included

                MFA, password recovery, email verification, OAuth2/OIDC, and full session management are not
                included. Before production, configure TLS, strong secrets, backups, database migrations, and
                integration tests against the database engine you intend to use.
                """.formatted(registration, config.loginIdentifier(), config.passwordEncoder());
        return """
                # Autenticação gerada pelo JInit

                Esta aplicação inclui autenticação local com JWT.

                ## Endpoints

                | Método | Endpoint | Acesso |
                |---|---|---|
                | POST | `/api/auth/register` | Registo público: %s |
                | POST | `/api/auth/login` | Público |
                | POST | `/api/auth/refresh` | Público, exige refresh token válido |
                | POST | `/api/auth/logout` | Utilizador autenticado |
                | GET | `/api/auth/me` | Utilizador autenticado |
                | GET | `/api/admin/ping` | `ROLE_ADMIN` |

                ## Limite de pedidos no login

                POST /api/auth/login permite 10 pedidos por IP em 5 minutos. Os pedidos seguintes recebem HTTP 429
                durante 15 minutos e Retry-After indica o tempo restante de bloqueio. O limite conta todos os pedidos
                ao login, não apenas credenciais inválidas. Development usa estado em memória por instância; perfis
                com Redis usam estado partilhado e operações atómicas.

                ## Criar o primeiro administrador

                O bootstrap está desactivado por padrão. No primeiro arranque, configura temporariamente:

                ```bash
                BOOTSTRAP_ADMIN_ENABLED=true
                BOOTSTRAP_ADMIN_USERNAME=admin
                BOOTSTRAP_ADMIN_EMAIL=admin@example.com
                BOOTSTRAP_ADMIN_PASSWORD=<uma palavra-passe única com pelo menos 16 caracteres>
                ```

                Depois de confirmar `ADMIN_BOOTSTRAP outcome=CREATED`, desactiva o bootstrap e remove a palavra-passe
                do ambiente. Nunca guardes estes valores no Git nem nos logs. Um administrador existente não é
                recriado e uma conta normal nunca é promovida automaticamente.

                ## Tokens

                Access tokens são JWT HS512 com a claim `roles`. Refresh tokens são valores opacos aleatórios
                armazenados apenas como hashes SHA-256. Cada refresh roda o token anterior; reutilização revoga
                a família. A rotação concorrente é serializada enquanto o registo do token está bloqueado.

                Desactivar uma conta impede novos logins e revoga refresh tokens. Access tokens anteriormente
                emitidos continuam válidos até expirarem; este starter não mantém uma denylist de access tokens.

                Identificador de login: `%s`; codificador: `%s`.
                O registo público é uma política definida durante a geração do projecto.

                ## Não incluído

                MFA, recuperação de password, verificação de email, OAuth2/OIDC e gestão completa de sessões
                não estão incluídos. Antes de produção, configura TLS, segredos fortes, backups, migrations de
                base de dados e testes de integração com o motor que pretendes utilizar.
                """.formatted(registration, config.loginIdentifier(), config.passwordEncoder());
    }

    static String authorizationTest(Layout layout, boolean publicRegistration) { return """
            package %s;

            import %s.AuthResponse;
            import %s.AuthService;
            import %s.LoginRequest;
            import %s.RegisterRequest;
            import %s.AppUser;
            import %s.UserRepository;
            import org.junit.jupiter.api.Test;
            import org.springframework.beans.factory.annotation.Autowired;
            import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
            import org.springframework.boot.test.context.SpringBootTest;
            import org.springframework.http.MediaType;
            import org.springframework.test.web.servlet.MockMvc;

            import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
            import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
            import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
            import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

            @SpringBootTest
            @AutoConfigureMockMvc
            class AuthApiAuthorizationTest {
                @Autowired MockMvc mvc;
                @Autowired AuthService service;
                @Autowired UserRepository users;

                @Test
                void anonymousAndRegularUserCannotAccessAdminEndpoint() throws Exception {
                    mvc.perform(get("/api/admin/ping")).andExpect(status().isUnauthorized());

                    String identifier = "rbac-" + java.util.UUID.randomUUID() + "@example.test";
                    String username = "rbac-" + java.util.UUID.randomUUID();
                    service.register(new RegisterRequest(username, identifier, "StrongPass123!"));
                    AuthResponse auth = service.login(new LoginRequest(identifier, "StrongPass123!"));

                    mvc.perform(get("/api/admin/ping")
                                    .header("Authorization", "Bearer " + auth.accessToken()))
                            .andExpect(status().isForbidden());

                    mvc.perform(get("/api/auth/me")
                                    .header("Authorization", "Bearer " + auth.accessToken()))
                            .andExpect(status().isOk());
                }

                @Test
                void loginEndpointEnforcesItsDedicatedPerIpRateLimit() throws Exception {
                    String clientIp = "198.51.100.27";
                    String body = "{\\\"identifier\\\":\\\"missing-user@example.test\\\",\\\"password\\\":\\\"WrongPassword123!\\\"}";
                    for (int attempt = 0; attempt < 10; attempt++) {
                        mvc.perform(post("/api/auth/login")
                                        .with(request -> { request.setRemoteAddr(clientIp); return request; })
                                        .contentType(MediaType.APPLICATION_JSON).content(body))
                                .andExpect(status().isUnauthorized());
                    }
                    mvc.perform(post("/api/auth/login")
                                    .with(request -> { request.setRemoteAddr(clientIp); return request; })
                                    .contentType(MediaType.APPLICATION_JSON).content(body))
                            .andExpect(status().isTooManyRequests())
                            .andExpect(header().exists("Retry-After"));
                }

                @Test
                void publicRegistrationRejectsRoleEscalationAttempt() throws Exception {
                    org.junit.jupiter.api.Assumptions.assumeTrue(%s);
                    String body = "{\\\"username\\\":\\\"esc-" + java.util.UUID.randomUUID()
                            + "\\\",\\\"email\\\":\\\"esc-" + java.util.UUID.randomUUID()
                            + "@example.test\\\",\\\"password\\\":\\\"StrongPass123!\\\",\\\"roles\\\":[\\\"ROLE_ADMIN\\\"]}";
                    mvc.perform(post("/api/auth/register")
                                    .contentType(MediaType.APPLICATION_JSON).content(body))
                            .andExpect(status().isBadRequest());
                }

                @Test
                void duplicateRegistrationIsRejectedWithConflict() throws Exception {
                    org.junit.jupiter.api.Assumptions.assumeTrue(%s);
                    String identifier = "dup-" + java.util.UUID.randomUUID() + "@example.test";
                    String username = "dup-" + java.util.UUID.randomUUID();
                    String body = "{\\\"username\\\":\\\"" + username + "\\\",\\\"email\\\":\\\"" + identifier
                            + "\\\",\\\"password\\\":\\\"StrongPass123!\\\"}";
                    mvc.perform(post("/api/auth/register")
                                    .contentType(MediaType.APPLICATION_JSON).content(body))
                            .andExpect(status().isOk());
                    mvc.perform(post("/api/auth/register")
                                    .contentType(MediaType.APPLICATION_JSON).content(body))
                            .andExpect(status().isConflict());
                }

                @Test
                void administratorRoleCanAccessAdminEndpoint() throws Exception {
                    String identifier = "admin-" + java.util.UUID.randomUUID() + "@example.test";
                    String username = "admin-" + java.util.UUID.randomUUID();
                    var registered = service.register(new RegisterRequest(username, identifier, "StrongPass123!"));
                    AppUser user = users.findById(registered.id()).orElseThrow();
                    user.setRoles("ROLE_ADMIN");
                    users.saveAndFlush(user);
                    AuthResponse auth = service.login(new LoginRequest(identifier, "StrongPass123!"));
                    mvc.perform(get("/api/admin/ping").header("Authorization", "Bearer " + auth.accessToken()))
                            .andExpect(status().isOk());
                }
            }
            """.formatted(layout.web(), layout.dto(), layout.service(), layout.dto(), layout.dto(), layout.model(), layout.repository(), publicRegistration, publicRegistration); }

    static String jwtNegativeCasesTest(String securityPackage) { return """
            package %s;

            import com.nimbusds.jose.JOSEObjectType;
            import com.nimbusds.jose.JWSAlgorithm;
            import com.nimbusds.jose.JWSHeader;
            import com.nimbusds.jose.crypto.MACSigner;
            import com.nimbusds.jwt.JWTClaimsSet;
            import com.nimbusds.jwt.SignedJWT;
            import java.nio.charset.StandardCharsets;
            import java.time.Instant;
            import java.util.Base64;
            import java.util.Date;
            import java.util.List;
            import java.util.UUID;
            import org.junit.jupiter.api.Test;
            import org.springframework.beans.factory.annotation.Autowired;
            import org.springframework.boot.test.context.SpringBootTest;
            import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
            import org.springframework.test.web.servlet.MockMvc;

            import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
            import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

            @SpringBootTest
            @AutoConfigureMockMvc
            class JwtNegativeCasesTest {
                @Autowired MockMvc mvc;
                @Autowired JwtProperties properties;
                @Autowired JwtTokenService tokens;

                @Test
                void validApplicationTokenIsAccepted() throws Exception {
                    String token = tokens.issueForAuthenticatedUser("jwt-negative", List.of("ROLE_ADMIN"));
                    mvc.perform(get("/api/admin/ping").header("Authorization", "Bearer " + token))
                            .andExpect(status().isOk());
                }

                @Test
                void malformedAndAlgorithmNoneTokensAreRejected() throws Exception {
                    expectUnauthorized("not-a-jwt");
                    String header = base64Url("{\\\"alg\\\":\\\"none\\\",\\\"typ\\\":\\\"JWT\\\"}");
                    long expires = Instant.now().plusSeconds(300).getEpochSecond();
                    String payload = base64Url("{\\\"sub\\\":\\\"jwt-negative\\\",\\\"iss\\\":\\\"" + properties.issuer()
                            + "\\\",\\\"aud\\\":[\\\"" + properties.audience() + "\\\"],\\\"exp\\\":" + expires + "}");
                    expectUnauthorized(header + "." + payload + ".");
                }

                @Test
                void unknownKidAndWrongSignatureAreRejected() throws Exception {
                    Instant now = Instant.now();
                    expectUnauthorized(sign(properties.issuer(), properties.audience(), "unknown-kid",
                            randomSecret(), now.minusSeconds(5), now.plusSeconds(300)));
                    expectUnauthorized(sign(properties.issuer(), properties.audience(), properties.currentKid(),
                            randomSecret(), now.minusSeconds(5), now.plusSeconds(300)));
                }

                @Test
                void expiredWrongIssuerAndWrongAudienceAreRejected() throws Exception {
                    Instant now = Instant.now();
                    byte[] currentSecret = Base64.getDecoder().decode(properties.currentSecret());
                    expectUnauthorized(sign(properties.issuer(), properties.audience(), properties.currentKid(),
                            currentSecret, now.minusSeconds(600), now.minusSeconds(300)));
                    expectUnauthorized(sign("https://evil.invalid/issuer", properties.audience(),
                            properties.currentKid(), currentSecret, now.minusSeconds(5), now.plusSeconds(300)));
                    expectUnauthorized(sign(properties.issuer(), "other-api", properties.currentKid(),
                            currentSecret, now.minusSeconds(5), now.plusSeconds(300)));
                }

                private void expectUnauthorized(String token) throws Exception {
                    mvc.perform(get("/api/admin/ping").header("Authorization", "Bearer " + token))
                            .andExpect(status().isUnauthorized());
                }

                static String sign(String issuer, String audience, String kid, byte[] secret,
                                           Instant issuedAt, Instant expiresAt) throws Exception {
                    JWTClaimsSet claims = new JWTClaimsSet.Builder()
                            .issuer(issuer).audience(audience).subject("jwt-negative")
                            .jwtID(UUID.randomUUID().toString())
                            .issueTime(Date.from(issuedAt)).notBeforeTime(Date.from(issuedAt))
                            .expirationTime(Date.from(expiresAt))
                            .claim("roles", List.of("ROLE_ADMIN")).build();
                    SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.HS512)
                            .keyID(kid).type(JOSEObjectType.JWT).build(), claims);
                    jwt.sign(new MACSigner(secret));
                    return jwt.serialize();
                }

                private static byte[] randomSecret() {
                    byte[] secret = new byte[64];
                    new java.security.SecureRandom().nextBytes(secret);
                    return secret;
                }

                static String base64Url(String value) {
                    return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.UTF_8));
                }
            }
            """.formatted(securityPackage); }

    static String authFlowTest(Layout layout, ProjectConfig config) { return """
            package %s;

            import %s.AuthException;
            import %s.AuthResponse;
            import %s.AuthService;
            import %s.LoginRequest;
            import %s.RefreshRequest;
            import %s.RegisterRequest;
            import %s.UserRepository;
            import %s.AppUser;
            import org.junit.jupiter.api.Test;
            import org.springframework.beans.factory.annotation.Autowired;
            import org.springframework.boot.test.context.SpringBootTest;

            import static org.junit.jupiter.api.Assertions.assertEquals;
            import static org.junit.jupiter.api.Assertions.assertNotEquals;
            import static org.junit.jupiter.api.Assertions.assertNotNull;
            import static org.junit.jupiter.api.Assertions.assertFalse;
            import static org.junit.jupiter.api.Assertions.assertThrows;
            import static org.junit.jupiter.api.Assertions.assertTrue;

            @SpringBootTest
            class AuthFlowTest {
                @Autowired AuthService service;
                @Autowired UserRepository users;

                @Test
                void passwordIsStoredHashedWithConfiguredEncoder() {
                    String identifier = "hash-" + java.util.UUID.randomUUID() + "@example.test";
                    String username = "hash-" + java.util.UUID.randomUUID();
                    var registered = service.register(new RegisterRequest(username, identifier, "StrongPass123!"));
                    String hash = users.findById(registered.id()).orElseThrow().getPasswordHash();
                    assertTrue(hash.startsWith("{%s}"));
                    assertFalse(hash.contains("StrongPass123!"));
                }

                @Test
                void registrationLoginRefreshReuseDetectionAndLogout() {
                    String identifier = "user-" + java.util.UUID.randomUUID() + "@example.test";
                    String username = "user-" + java.util.UUID.randomUUID();
                    var registered = service.register(new RegisterRequest(username, identifier, "StrongPass123!"));
                    assertEquals("ROLE_USER", registered.roles());
                    assertNotNull(registered.id());

                    AuthResponse first = service.login(new LoginRequest(identifier, "StrongPass123!"));
                    assertNotNull(first.accessToken());
                    assertNotNull(first.refreshToken());

                    AuthResponse rotated = service.refresh(new RefreshRequest(first.refreshToken()));
                    assertNotEquals(first.refreshToken(), rotated.refreshToken());

                    assertThrows(AuthException.class, () -> service.refresh(new RefreshRequest(first.refreshToken())));
                    assertThrows(AuthException.class, () -> service.refresh(new RefreshRequest(rotated.refreshToken())));

                    AuthResponse again = service.login(new LoginRequest(identifier, "StrongPass123!"));
                    Long ownUserId = users.findByEmailIgnoreCase(identifier).orElseThrow().getId();
                    service.logout(new RefreshRequest(again.refreshToken()), ownUserId);
                    assertThrows(AuthException.class, () -> service.refresh(new RefreshRequest(again.refreshToken())));
                }

                @Test
                void logoutCannotRevokeAnotherUsersRefreshToken() {
                    String firstEmail = "logout-a-" + java.util.UUID.randomUUID() + "@example.test";
                    String secondEmail = "logout-b-" + java.util.UUID.randomUUID() + "@example.test";
                    service.register(new RegisterRequest("logout-a-" + java.util.UUID.randomUUID(), firstEmail, "StrongPass123!"));
                    service.register(new RegisterRequest("logout-b-" + java.util.UUID.randomUUID(), secondEmail, "StrongPass123!"));
                    AuthResponse first = service.login(new LoginRequest(firstEmail, "StrongPass123!"));
                    AuthResponse second = service.login(new LoginRequest(secondEmail, "StrongPass123!"));
                    Long firstUserId = users.findByEmailIgnoreCase(firstEmail).orElseThrow().getId();
                    service.logout(new RefreshRequest(second.refreshToken()), firstUserId);
                    assertNotNull(service.refresh(new RefreshRequest(second.refreshToken())).refreshToken());
                    assertNotNull(first.accessToken());
                }

                @Test
                void concurrentRefreshRequestsCannotCreateTwoValidSuccessors() throws Exception {
                    String identifier = "race-" + java.util.UUID.randomUUID() + "@example.test";
                    String username = "race-" + java.util.UUID.randomUUID();
                    service.register(new RegisterRequest(username, identifier, "StrongPass123!"));
                    AuthResponse auth = service.login(new LoginRequest(identifier, "StrongPass123!"));

                    java.util.concurrent.ExecutorService executor = java.util.concurrent.Executors.newFixedThreadPool(2);
                    java.util.concurrent.CountDownLatch ready = new java.util.concurrent.CountDownLatch(2);
                    java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
                    java.util.concurrent.Callable<AuthResponse> refresh = () -> {
                        ready.countDown();
                        if (!start.await(5, java.util.concurrent.TimeUnit.SECONDS)) throw new IllegalStateException("Start timed out");
                        try { return service.refresh(new RefreshRequest(auth.refreshToken())); }
                        catch (AuthException rejected) { return null; }
                    };
                    try {
                        var first = executor.submit(refresh);
                        var second = executor.submit(refresh);
                        assertTrue(ready.await(5, java.util.concurrent.TimeUnit.SECONDS));
                        start.countDown();
                        AuthResponse one = first.get(15, java.util.concurrent.TimeUnit.SECONDS);
                        AuthResponse two = second.get(15, java.util.concurrent.TimeUnit.SECONDS);
                        assertNotEquals(one == null, two == null, "exactly one concurrent refresh is initially accepted");
                        AuthResponse accepted = one == null ? two : one;
                        assertThrows(AuthException.class, () -> service.refresh(new RefreshRequest(accepted.refreshToken())));
                    } finally {
                        executor.shutdownNow();
                    }
                }

                @Test
                void disabledAccountCannotRefresh() {
                    String identifier = "disabled-" + java.util.UUID.randomUUID() + "@example.test";
                    String username = "disabled-" + java.util.UUID.randomUUID();
                    var registered = service.register(new RegisterRequest(username, identifier, "StrongPass123!"));
                    AuthResponse auth = service.login(new LoginRequest(identifier, "StrongPass123!"));
                    AppUser user = users.findById(registered.id()).orElseThrow();
                    user.setEnabled(false);
                    users.saveAndFlush(user);
                    assertThrows(AuthException.class, () -> service.refresh(new RefreshRequest(auth.refreshToken())));
                    assertThrows(AuthException.class, () -> service.refresh(new RefreshRequest(auth.refreshToken())));
                }

                @Test
                void invalidCredentialsAreRejected() {
                    assertThrows(AuthException.class,
                            () -> service.login(new LoginRequest("nobody@example.test", "StrongPass123!")));
                }
            }
            """.formatted(layout.service(), layout.service(), layout.dto(), layout.service(), layout.dto(),
            layout.dto(), layout.dto(), layout.repository(), layout.model(), config.passwordEncoder()); }
}
