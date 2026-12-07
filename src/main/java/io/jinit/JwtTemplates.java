package io.jinit;

/** Templates de emissão, validação e rotação de JWT. */
final class JwtTemplates {
    private JwtTemplates() {}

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
}
