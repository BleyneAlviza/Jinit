package io.jinit.generator;

import io.jinit.domain.ProjectConfig;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Gera estruturas e contratos das funcionalidades opcionais seleccionadas. */
public final class ProjectModuleGenerator {
    private ProjectModuleGenerator() { }

    public static void apply(ProjectConfig config, Path root) throws IOException {
        String p = config.packageName();
        boolean pt = config.projectLanguage().equalsIgnoreCase("pt");
        for (String module : config.selectedModules()) {
            write(root.resolve("docs/modules/" + module.toUpperCase(java.util.Locale.ROOT) + ".md"), moduleGuide(module, pt));
            switch (module) {
                case "payments" -> payments(p, root, pt);
                case "webhooks" -> webhooks(p, root, pt);
                case "idempotency" -> idempotency(p, root, pt);
                case "account-recovery" -> accountRecovery(p, root, pt);
                case "resource-ownership" -> resourceOwnership(p, root, pt);
                case "supply-chain-security" -> supplyChainSecurity(root, pt);
                case "notifications" -> notifications(p, root, pt);
                case "audit" -> audit(p, root, pt);
                case "secure-uploads" -> uploads(p, root, pt);
                case "mfa-totp" -> mfa(p, root, pt);
                case "webauthn" -> webauthn(p, root, pt);
                case "ssrf-protection" -> ssrf(p, root, pt);
                case "password-breach-check" -> breach(p, root, pt);
                case "field-encryption" -> encryption(p, root, pt);
                case "observability" -> { /* Actuator is already part of the mandatory dependency set. */ }
                default -> throw new IllegalArgumentException("Unknown project module: " + module);
            }
        }
    }

    private static void payments(String p, Path root, boolean pt) throws IOException {
        String basePackage = p + ".modules.payments";
        Path base = root.resolve("src/main/java").resolve(basePackage.replace('.', '/'));
        write(base.resolve("domain/PaymentRequest.java"), """
                package %s.domain;
                import jakarta.validation.constraints.NotBlank;
                import jakarta.validation.constraints.NotNull;
                import jakarta.validation.constraints.Pattern;
                import jakarta.validation.constraints.Positive;
                import jakarta.validation.constraints.Size;
                import java.math.BigDecimal;

                public record PaymentRequest(
                    @NotBlank @Size(max = 100) String orderReference,
                    @NotNull @Positive BigDecimal amount,
                    @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency) { }
                """.formatted(basePackage));
        write(base.resolve("domain/PaymentResult.java"), """
                package %s.domain;
                import java.time.Instant;
                /** PENDING is not proof that money was received. */
                public record PaymentResult(String reference, String status, Instant createdAt) { }
                """.formatted(basePackage));
        write(base.resolve("application/PaymentGateway.java"), """
                package %s.application;
                import %s.domain.PaymentRequest;
                import %s.domain.PaymentResult;
                /** Provider port: implement an adapter for the chosen payment gateway. */
                public interface PaymentGateway {
                    PaymentResult %s(PaymentRequest request);
                }
                """.formatted(basePackage, basePackage, basePackage, pt ? "iniciarPagamento" : "initiatePayment"));
        write(base.resolve("application/PaymentService.java"), """
                package %s.application;
                import %s.domain.PaymentRequest;
                import %s.domain.PaymentResult;
                import %s.modules.idempotency.IdempotencyService;
                import org.springframework.http.HttpStatus;
                import org.springframework.stereotype.Service;
                import org.springframework.web.server.ResponseStatusException;
                @Service
                public class PaymentService {
                    private final PaymentGateway gateway;
                    private final IdempotencyService idempotency;
                    public PaymentService(PaymentGateway gateway, IdempotencyService idempotency) {
                        this.gateway = gateway;
                        this.idempotency = idempotency;
                    }
                    public PaymentResult %s(PaymentRequest request, String authenticatedSubject, String idempotencyKey) {
                        if (authenticatedSubject == null || authenticatedSubject.isBlank()) {
                            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
                        }
                        if (!idempotency.%s("payments:" + authenticatedSubject, idempotencyKey)) {
                            throw new ResponseStatusException(HttpStatus.CONFLICT, "%s");
                        }
                        return gateway.%s(request);
                    }
                }
                """.formatted(basePackage, basePackage, basePackage, p,
                pt ? "criarPagamento" : "createPayment",
                pt ? "reservar" : "reserve",
                pt ? "Chave de idempotência já utilizada" : "Idempotency key already used",
                pt ? "iniciarPagamento" : "initiatePayment"));
        write(base.resolve("infrastructure/UnconfiguredPaymentGateway.java"), """
                package %s.infrastructure;
                import %s.application.PaymentGateway;
                import %s.domain.PaymentRequest;
                import %s.domain.PaymentResult;
                import org.springframework.stereotype.Component;
                /** Safe default: never reports a payment as successful without a provider integration. */
                @Component
                public class UnconfiguredPaymentGateway implements PaymentGateway {
                    @Override public PaymentResult %s(PaymentRequest request) {
                        throw new IllegalStateException("Configure a real payment provider adapter before accepting payments.");
                    }
                }
                """.formatted(basePackage, basePackage, basePackage, basePackage, pt ? "iniciarPagamento" : "initiatePayment"));
        write(base.resolve("api/PaymentController.java"), """
                package %s.api;
                import %s.application.PaymentService;
                import %s.domain.PaymentRequest;
                import %s.domain.PaymentResult;
                import jakarta.validation.Valid;
                import java.security.Principal;
                import org.springframework.http.ResponseEntity;
                import org.springframework.web.bind.annotation.PostMapping;
                import org.springframework.web.bind.annotation.RequestBody;
                import org.springframework.web.bind.annotation.RequestHeader;
                import org.springframework.web.bind.annotation.RequestMapping;
                import org.springframework.web.bind.annotation.RestController;
                @RestController
                @RequestMapping("/api/payments")
                public class PaymentController {
                    private final PaymentService service;
                    public PaymentController(PaymentService service) { this.service = service; }
                    @PostMapping
                    public ResponseEntity<PaymentResult> %s(
                            @RequestHeader("Idempotency-Key") String idempotencyKey,
                            @Valid @RequestBody PaymentRequest request,
                            Principal principal) {
                        if (principal == null || principal.getName() == null || principal.getName().isBlank()) {
                            return ResponseEntity.status(401).build();
                        }
                        return ResponseEntity.accepted().body(service.%s(request, principal.getName(), idempotencyKey));
                    }
                }
                """.formatted(basePackage, basePackage, basePackage, basePackage,
                pt ? "criar" : "create", pt ? "criarPagamento" : "createPayment"));
    }

    private static void webhooks(String p, Path root, boolean pt) throws IOException {
        String basePackage = p + ".modules.webhooks";
        Path base = root.resolve("src/main/java").resolve(basePackage.replace('.', '/'));
        write(base.resolve("WebhookSignatureVerifier.java"), """
                package %s;
                import java.nio.charset.StandardCharsets;
                import java.security.MessageDigest;
                import java.time.Instant;
                import javax.crypto.Mac;
                import javax.crypto.spec.SecretKeySpec;
                import org.springframework.beans.factory.annotation.Value;
                import org.springframework.stereotype.Component;

                /** HMAC-SHA256 + timestamp tolerance. Match the exact signing format required by the provider. */
                @Component
                public class WebhookSignatureVerifier {
                    private final String secret;
                    public WebhookSignatureVerifier(@Value("${JINIT_WEBHOOK_SECRET:}") String secret) { this.secret = secret; }

                    public boolean %s(String timestamp, String payload, String signature) {
                        if (secret == null || secret.isBlank() || timestamp == null || payload == null || signature == null) return false;
                        try {
                            long seconds = Long.parseLong(timestamp);
                            long now = Instant.now().getEpochSecond();
                            if (seconds < now - 300 || seconds > now + 300) return false;
                            Mac mac = Mac.getInstance("HmacSHA256");
                            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
                            byte[] expected = mac.doFinal((timestamp + "." + payload).getBytes(StandardCharsets.UTF_8));
                            String supplied = signature.startsWith("sha256=") ? signature.substring(7) : signature;
                            byte[] actual = java.util.HexFormat.of().parseHex(supplied);
                            return MessageDigest.isEqual(expected, actual);
                        } catch (Exception invalid) { return false; }
                    }
                }
                """.formatted(basePackage, pt ? "verificar" : "verify"));
        write(base.resolve("WebhookEvent.java"), """
                package %s;
                import jakarta.persistence.Column;
                import jakarta.persistence.Entity;
                import jakarta.persistence.Id;
                import jakarta.persistence.Table;
                import java.time.Instant;
                @Entity
                @Table(name = "jinit_webhook_events")
                public class WebhookEvent {
                    @Id @Column(name = "event_id", nullable = false, length = 160)
                    private String eventId;
                    @Column(name = "payload_sha256", nullable = false, length = 64)
                    private String payloadSha256;
                    @Column(name = "received_at", nullable = false)
                    private Instant receivedAt = Instant.now();
                    protected WebhookEvent() { }
                    public WebhookEvent(String eventId, String payloadSha256) {
                        this.eventId = eventId;
                        this.payloadSha256 = payloadSha256;
                    }
                    public String getEventId() { return eventId; }
                    public String getPayloadSha256() { return payloadSha256; }
                    public Instant getReceivedAt() { return receivedAt; }
                }
                """.formatted(basePackage));
        write(base.resolve("WebhookEventRepository.java"), """
                package %s;
                import org.springframework.data.jpa.repository.JpaRepository;
                public interface WebhookEventRepository extends JpaRepository<WebhookEvent, String> { }
                """.formatted(basePackage));
        write(base.resolve("WebhookEventStore.java"), """
                package %s;
                import java.nio.charset.StandardCharsets;
                import java.security.MessageDigest;
                import org.springframework.dao.DataIntegrityViolationException;
                import org.springframework.stereotype.Service;
                @Service
                public class WebhookEventStore {
                    private final WebhookEventRepository repository;
                    public WebhookEventStore(WebhookEventRepository repository) { this.repository = repository; }
                    /** Stores only the event ID and payload hash; never persists provider payloads or personal data. */
                    public boolean %s(String eventId, String payload) {
                        if (eventId == null || eventId.isBlank() || eventId.length() > 160 || payload == null) return false;
                        try {
                            byte[] digest = MessageDigest.getInstance("SHA-256").digest(payload.getBytes(StandardCharsets.UTF_8));
                            String hash = java.util.HexFormat.of().formatHex(digest);
                            repository.saveAndFlush(new WebhookEvent(eventId, hash));
                            return true;
                        } catch (DataIntegrityViolationException duplicate) {
                            return false;
                        } catch (java.security.NoSuchAlgorithmException impossible) {
                            throw new IllegalStateException("SHA-256 is unavailable", impossible);
                        }
                    }
                }
                """.formatted(basePackage, pt ? "registarEvento" : "registerEvent"));
        write(base.resolve("WebhookController.java"), """
                package %s;
                import org.springframework.http.HttpStatus;
                import org.springframework.http.ResponseEntity;
                import org.springframework.web.bind.annotation.PostMapping;
                import org.springframework.web.bind.annotation.RequestBody;
                import org.springframework.web.bind.annotation.RequestHeader;
                import org.springframework.web.bind.annotation.RequestMapping;
                import org.springframework.web.bind.annotation.RestController;

                /** Validates authenticity only. Payment completion still requires provider reconciliation. */
                @RestController
                @RequestMapping("/api/webhooks")
                public class WebhookController {
                    private final WebhookSignatureVerifier verifier;
                    private final WebhookEventStore eventStore;
                    public WebhookController(WebhookSignatureVerifier verifier, WebhookEventStore eventStore) {
                        this.verifier = verifier;
                        this.eventStore = eventStore;
                    }

                    @PostMapping("/inbound")
                    public ResponseEntity<Void> %s(
                            @RequestHeader("X-Webhook-Timestamp") String timestamp,
                            @RequestHeader("X-Webhook-Signature") String signature,
                            @RequestHeader("X-Webhook-Event-Id") String eventId,
                            @RequestBody String payload) {
                        if (eventId == null || eventId.isBlank() || eventId.length() > 160) {
                            return ResponseEntity.badRequest().build();
                        }
                        if (!verifier.%s(timestamp, payload, signature)) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
                        eventStore.%s(eventId, payload);
                        return ResponseEntity.accepted().build();
                    }
                }
                """.formatted(basePackage, pt ? "receber" : "receive",
                pt ? "verificar" : "verify", pt ? "registarEvento" : "registerEvent"));
    }

    private static void idempotency(String p, Path root, boolean pt) throws IOException {
        String basePackage = p + ".modules.idempotency";
        Path base = root.resolve("src/main/java").resolve(basePackage.replace('.', '/'));
        write(base.resolve("IdempotencyRecord.java"), """
                package %s;
                import jakarta.persistence.Column;
                import jakarta.persistence.Entity;
                import jakarta.persistence.Id;
                import jakarta.persistence.Table;
                import java.time.Instant;
                @Entity
                @Table(name = "jinit_idempotency_keys")
                public class IdempotencyRecord {
                    @Id @Column(name = "idempotency_key_hash", nullable = false, length = 64)
                    private String keyHash;
                    @Column(name = "created_at", nullable = false)
                    private Instant createdAt = Instant.now();
                    protected IdempotencyRecord() { }
                    public IdempotencyRecord(String keyHash) { this.keyHash = keyHash; }
                    public String getKeyHash() { return keyHash; }
                    public Instant getCreatedAt() { return createdAt; }
                }
                """.formatted(basePackage));
        write(base.resolve("IdempotencyRecordRepository.java"), """
                package %s;
                import org.springframework.data.jpa.repository.JpaRepository;
                /** Spring Data repository contracts remain in English. */
                public interface IdempotencyRecordRepository extends JpaRepository<IdempotencyRecord, String> { }
                """.formatted(basePackage));
        write(base.resolve("IdempotencyService.java"), """
                package %s;
                import java.nio.charset.StandardCharsets;
                import java.security.MessageDigest;
                import java.security.NoSuchAlgorithmException;
                import org.springframework.dao.DataIntegrityViolationException;
                import org.springframework.http.HttpStatus;
                import org.springframework.stereotype.Service;
                import org.springframework.web.server.ResponseStatusException;
                @Service
                public class IdempotencyService {
                    private final IdempotencyRecordRepository repository;
                    public IdempotencyService(IdempotencyRecordRepository repository) { this.repository = repository; }
                    /**
                     * A unique primary key makes the insert the atomic claim operation.
                     * Do not put an outer transaction around this method: a duplicate insert
                     * must roll back independently before it is reported as an existing key.
                     * Only a namespaced SHA-256 digest is stored; the client key is never persisted.
                     */
                    public boolean %s(String namespace, String key) {
                        if (namespace == null || namespace.isBlank() || namespace.length() > 160
                                || namespace.chars().anyMatch(Character::isISOControl)) {
                            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "%s");
                        }
                        if (key == null || !key.matches("[A-Za-z0-9._~-]{16,128}")) {
                            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "%s");
                        }
                        try {
                            byte[] digest = MessageDigest.getInstance("SHA-256")
                                    .digest((namespace + ":" + key).getBytes(StandardCharsets.UTF_8));
                            String keyHash = java.util.HexFormat.of().formatHex(digest);
                            repository.saveAndFlush(new IdempotencyRecord(keyHash));
                            return true;
                        } catch (DataIntegrityViolationException duplicate) {
                            return false;
                        } catch (NoSuchAlgorithmException impossible) {
                            throw new IllegalStateException("SHA-256 is unavailable", impossible);
                        }
                    }
                }
                """.formatted(basePackage, pt ? "reservar" : "reserve",
                pt ? "Namespace de idempotência inválido" : "Invalid idempotency namespace",
                pt ? "Idempotency-Key deve conter entre 16 e 128 caracteres seguros" : "Idempotency-Key must contain 16 to 128 safe characters"));
    }

    private static void notifications(String p, Path root, boolean pt) throws IOException {
        String basePackage = p + ".modules.notifications";
        Path base = root.resolve("src/main/java").resolve(basePackage.replace('.', '/'));
        write(base.resolve("NotificationChannel.java"), """
                package %s;
                public interface NotificationChannel { void %s(String destination, String message); }
                """.formatted(basePackage, pt ? "enviar" : "send"));
        write(base.resolve("LoggingNotificationChannel.java"), """
                package %s;
                import org.slf4j.Logger;
                import org.slf4j.LoggerFactory;
                import org.springframework.stereotype.Component;
                /** Development adapter. It never logs message content or credentials. */
                @Component
                public class LoggingNotificationChannel implements NotificationChannel {
                    private static final Logger log = LoggerFactory.getLogger(LoggingNotificationChannel.class);
                    @Override public void %s(String destination, String message) {
                        log.info("Notification accepted by development adapter");
                    }
                }
                """.formatted(basePackage, pt ? "enviar" : "send"));
        write(base.resolve("NotificationService.java"), """
                package %s;
                import org.springframework.stereotype.Service;
                @Service
                public class NotificationService {
                    private final NotificationChannel channel;
                    public NotificationService(NotificationChannel channel) { this.channel = channel; }
                    public void %s(String destination, String message) { channel.%s(destination, message); }
                }
                """.formatted(basePackage, pt ? "notificar" : "notify", pt ? "enviar" : "send"));
    }

    private static void audit(String p, Path root, boolean pt) throws IOException {
        String basePackage = p + ".modules.audit";
        Path base = root.resolve("src/main/java").resolve(basePackage.replace('.', '/'));
        write(base.resolve("AuditTrail.java"), """
                package %s;
                public interface AuditTrail { void %s(String action, String subjectId); }
                """.formatted(basePackage, pt ? "registar" : "record"));
        write(base.resolve("Slf4jAuditTrail.java"), """
                package %s;
                import org.slf4j.Logger;
                import org.slf4j.LoggerFactory;
                import org.springframework.stereotype.Component;
                /** Never pass passwords, tokens, payment credentials or raw personal data to this audit adapter. */
                @Component
                public class Slf4jAuditTrail implements AuditTrail {
                    private static final Logger log = LoggerFactory.getLogger(Slf4jAuditTrail.class);
                    @Override public void %s(String action, String subjectId) {
                        log.info("audit action={} subjectId={}", action, subjectId);
                    }
                }
                """.formatted(basePackage, pt ? "registar" : "record"));
    }

    private static void uploads(String p, Path root, boolean pt) throws IOException {
        String basePackage = p + ".modules.uploads";
        Path base = root.resolve("src/main/java").resolve(basePackage.replace('.', '/'));
        write(base.resolve("UploadScanner.java"), """
                package %s;
                public interface UploadScanner { boolean %s(byte[] content); }
                """.formatted(basePackage, pt ? "analisar" : "scan"));
        write(base.resolve("UploadPolicy.java"), """
                package %s;
                public final class UploadPolicy {
                    public static final long MAX_UPLOAD_BYTES = 10L * 1024 * 1024;
                    private UploadPolicy() { }
                    public static void %s(long size) {
                        if (size < 1 || size > MAX_UPLOAD_BYTES) throw new IllegalArgumentException("Upload size rejected");
                    }
                }
                """.formatted(basePackage, pt ? "validarTamanho" : "validateSize"));
    }

    private static void mfa(String p, Path root, boolean pt) throws IOException {
        String basePackage = p + ".modules.mfa";
        Path base = root.resolve("src/main/java").resolve(basePackage.replace('.', '/'));
        write(base.resolve("TotpProvider.java"), """
                package %s;
                /** Implement RFC 6238 provisioning, replay prevention and recovery codes before enabling MFA. */
                public interface TotpProvider { boolean %s(String subjectId, String oneTimeCode); }
                """.formatted(basePackage, pt ? "verificarCodigo" : "verifyCode"));
    }

    private static void resourceOwnership(String p, Path root, boolean pt) throws IOException {
        String basePackage = p + ".modules.authorization";
        Path base = root.resolve("src/main/java").resolve(basePackage.replace('.', '/'));
        write(base.resolve("ResourceOwnershipPolicy.java"), """
                package %s;
                import org.springframework.security.access.AccessDeniedException;

                /**
                 * Apply this policy in every resource endpoint/use case.
                 * A contract alone does not prevent IDOR; callers must pass the authenticated subject
                 * and the owner loaded from the database, never an owner ID trusted from the request.
                 */
                public interface ResourceOwnershipPolicy {
                    boolean %s(String authenticatedSubjectId, String resourceOwnerId);

                    default void %s(String authenticatedSubjectId, String resourceOwnerId) {
                        if (!%s(authenticatedSubjectId, resourceOwnerId)) {
                            throw new AccessDeniedException("Resource access denied");
                        }
                    }
                }
                """.formatted(basePackage, pt ? "podeAceder" : "canAccess",
                pt ? "exigirAcesso" : "requireAccess", pt ? "podeAceder" : "canAccess"));
        write(root.resolve("docs/modules/RESOURCE-OWNERSHIP-CHECKLIST.md"), pt
                ? "# Resource Ownership / IDOR\n\n- Obtém o owner a partir da BD, nunca do body/query do cliente.\n- Aplica a política em cada leitura, alteração, remoção, exportação e download.\n- Testa utilizador A a tentar aceder a recursos do utilizador B.\n- Verifica também tenant, organização e permissões por papel.\n- Um contrato gerado não aplica autorização automaticamente a endpoints futuros.\n"
                : "# Resource Ownership / IDOR\n\n- Load the owner from the database, never from client-controlled body/query fields.\n- Apply the policy to every read, update, delete, export and download.\n- Test user A attempting to access user B resources.\n- Also verify tenant, organization and role-level permissions.\n- A generated contract does not automatically authorize future endpoints.\n");
    }

    private static void accountRecovery(String p, Path root, boolean pt) throws IOException {
        String basePackage = p + ".modules.accountrecovery";
        Path base = root.resolve("src/main/java").resolve(basePackage.replace('.', '/'));
        write(base.resolve("AccountRecoveryToken.java"), """
                package %s;
                import jakarta.persistence.Column;
                import jakarta.persistence.Entity;
                import jakarta.persistence.Id;
                import jakarta.persistence.Table;
                import jakarta.persistence.Version;
                import java.time.Instant;

                @Entity
                @Table(name = "account_recovery_tokens")
                public class AccountRecoveryToken {
                    @Id
                    @Column(name = "token_hash", nullable = false, length = 64)
                    private String tokenHash;
                    @Column(name = "subject_id", nullable = false, length = 120)
                    private String subjectId;
                    @Column(name = "expires_at", nullable = false)
                    private Instant expiresAt;
                    @Column(name = "used_at")
                    private Instant usedAt;
                    @Version
                    private long version;
                    protected AccountRecoveryToken() { }
                    public AccountRecoveryToken(String tokenHash, String subjectId, Instant expiresAt) {
                        this.tokenHash = tokenHash;
                        this.subjectId = subjectId;
                        this.expiresAt = expiresAt;
                    }
                    public String getTokenHash() { return tokenHash; }
                    public String getSubjectId() { return subjectId; }
                    public Instant getExpiresAt() { return expiresAt; }
                    public Instant getUsedAt() { return usedAt; }
                }
                """.formatted(basePackage));
        write(base.resolve("AccountRecoveryTokenRepository.java"), """
                package %s;
                import java.time.Instant;
                import org.springframework.data.jpa.repository.JpaRepository;
                import org.springframework.data.jpa.repository.Modifying;
                import org.springframework.data.jpa.repository.Query;
                import org.springframework.data.repository.query.Param;

                public interface AccountRecoveryTokenRepository extends JpaRepository<AccountRecoveryToken, String> {
                    @Modifying
                    @Query("update AccountRecoveryToken t set t.usedAt = :now "
                         + "where t.tokenHash = :tokenHash and t.usedAt is null and t.expiresAt > :now")
                    int %s(@Param("tokenHash") String tokenHash, @Param("now") Instant now);
                }
                """.formatted(basePackage, pt ? "marcarComoUtilizado" : "markAsUsed"));
        write(base.resolve("AccountRecoveryService.java"), """
                package %s;
                import java.nio.charset.StandardCharsets;
                import java.security.MessageDigest;
                import java.security.SecureRandom;
                import java.time.Duration;
                import java.time.Instant;
                import java.util.Base64;
                import org.springframework.stereotype.Service;
                import org.springframework.transaction.annotation.Transactional;

                /**
                 * Produces an opaque one-time token. Deliver it through a verified out-of-band channel.
                 * The raw token is returned once and must never be logged or stored.
                 * Consuming the token does not itself reset a password or prove the requester identity.
                 */
                @Service
                public class AccountRecoveryService {
                    private static final Duration TOKEN_TTL = Duration.ofMinutes(15);
                    private static final SecureRandom RANDOM = new SecureRandom();
                    private final AccountRecoveryTokenRepository repository;

                    public AccountRecoveryService(AccountRecoveryTokenRepository repository) {
                        this.repository = repository;
                    }

                    public IssuedRecoveryToken %s(String subjectId) {
                        if (subjectId == null || subjectId.isBlank() || subjectId.length() > 120) {
                            throw new IllegalArgumentException("Invalid subject");
                        }
                        byte[] bytes = new byte[32];
                        RANDOM.nextBytes(bytes);
                        String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
                        Instant expiresAt = Instant.now().plus(TOKEN_TTL);
                        repository.save(new AccountRecoveryToken(%s(raw), subjectId, expiresAt));
                        return new IssuedRecoveryToken(subjectId, raw, expiresAt);
                    }

                    @Transactional
                    public boolean %s(String rawToken) {
                        if (rawToken == null || rawToken.length() < 32 || rawToken.length() > 128) return false;
                        return repository.%s(%s(rawToken), Instant.now()) == 1;
                    }

                    private String %s(String raw) {
                        try {
                            byte[] digest = MessageDigest.getInstance("SHA-256")
                                    .digest(raw.getBytes(StandardCharsets.UTF_8));
                            return java.util.HexFormat.of().formatHex(digest);
                        } catch (java.security.NoSuchAlgorithmException impossible) {
                            throw new IllegalStateException("SHA-256 is unavailable", impossible);
                        }
                    }

                    public record IssuedRecoveryToken(String subjectId, String rawToken, Instant expiresAt) { }
                }
                """.formatted(basePackage, pt ? "emitirToken" : "issueToken",
                pt ? "calcularHash" : "hash", pt ? "consumirToken" : "consumeToken",
                pt ? "marcarComoUtilizado" : "markAsUsed", pt ? "calcularHash" : "hash",
                pt ? "calcularHash" : "hash"));
        write(root.resolve("docs/modules/ACCOUNT-RECOVERY.md"), pt
                ? "# Account Recovery\n\nO scaffold emite tokens opacos aleatórios de 256 bits, armazena apenas SHA-256, expira em 15 minutos e permite consumo atómico de utilização única.\n\nAntes de produção: usa resposta genérica para evitar enumeração de contas; limita pedidos por IP e conta; entrega o token por canal previamente verificado; protege o fluxo contra abuso; após consumir, aplica a alteração de password numa transacção e revoga sessões/refresh tokens. Nunca registes o token original.\n"
                : "# Account Recovery\n\nThe scaffold issues opaque 256-bit random tokens, stores only SHA-256 hashes, expires them after 15 minutes and supports atomic one-time consumption.\n\nBefore production: use generic responses to prevent account enumeration; rate-limit by IP and account; deliver the token through a previously verified channel; protect the flow against abuse; after consumption, change the password transactionally and revoke sessions/refresh tokens. Never log the raw token.\n");
    }

    private static void supplyChainSecurity(Path root, boolean pt) throws IOException {
        String security = """
                name: security

                on:
                  push:
                  pull_request:
                  schedule:
                    - cron: '23 4 * * 1'
                  workflow_dispatch:

                permissions:
                  contents: read

                jobs:
                  secrets:
                    name: Secret scanning
                    runs-on: ubuntu-latest
                    steps:
                      - uses: actions/checkout@v7
                        with:
                          fetch-depth: 0
                      - uses: gitleaks/gitleaks-action@v3
                        env:
                          GITHUB_TOKEN: ${{ secrets.GITHUB_TOKEN }}
                          GITLEAKS_LICENSE: ${{ secrets.GITLEAKS_LICENSE }}

                  codeql:
                    name: CodeQL SAST
                    runs-on: ubuntu-latest
                    permissions:
                      contents: read
                      actions: read
                    steps:
                      - uses: actions/checkout@v7
                      - uses: actions/setup-java@v6
                        with:
                          distribution: temurin
                          java-version: '21'
                          cache: maven
                      - uses: github/codeql-action/init@v4
                        with:
                          languages: java-kotlin
                          build-mode: manual
                      - run: mvn --batch-mode --no-transfer-progress -DskipTests compile
                      - uses: github/codeql-action/analyze@v4
                        with:
                          upload: never
                          output: codeql-results
                      - uses: actions/upload-artifact@v4
                        if: always() && hashFiles('codeql-results/**/*.sarif') != ''
                        with:
                          name: codeql-sarif
                          path: codeql-results/

                  dependencies:
                    name: Trivy dependency and configuration scan
                    runs-on: ubuntu-latest
                    permissions:
                      contents: read
                    steps:
                      - uses: actions/checkout@v7
                      - uses: aquasecurity/trivy-action@v0.36.0
                        with:
                          scan-type: fs
                          scan-ref: .
                          scanners: vuln,misconfig,secret,license
                          format: sarif
                          output: trivy-results.sarif
                          severity: HIGH,CRITICAL
                          exit-code: '1'
                      - uses: actions/upload-artifact@v4
                        if: always() && hashFiles('trivy-results.sarif') != ''
                        with:
                          name: trivy-sarif
                          path: trivy-results.sarif
                      - name: Generate CycloneDX SBOM
                        if: always()
                        uses: aquasecurity/trivy-action@v0.36.0
                        with:
                          scan-type: fs
                          scan-ref: .
                          format: cyclonedx
                          output: sbom.cdx.json
                          exit-code: '0'
                      - uses: actions/upload-artifact@v4
                        if: always() && hashFiles('sbom.cdx.json') != ''
                        with:
                          name: cyclonedx-sbom
                          path: sbom.cdx.json
                """;
        write(root.resolve(".github/workflows/security.yml"), security);
        write(root.resolve(".github/dependabot.yml"), """
                version: 2
                updates:
                  - package-ecosystem: maven
                    directory: /
                    schedule:
                      interval: weekly
                    open-pull-requests-limit: 10
                  - package-ecosystem: github-actions
                    directory: /
                    schedule:
                      interval: weekly
                    open-pull-requests-limit: 10
                """);
        write(root.resolve("SECURITY.md"), pt
                ? "# Política de Segurança\n\nNão publiques detalhes exploráveis em issues públicas. Contacta os mantenedores em privado com versão, impacto e passos de reprodução. Mantém dependências actualizadas, revê os alertas e executa a suite de testes antes de integrar alterações. Configura branch protection, revisão obrigatória, 2FA e contactos privados directamente nas definições do GitHub.\n\nO pipeline incluído executa secret scanning, CodeQL, Trivy e gera um SBOM CycloneDX. A sua presença não substitui revisão humana, pentest ou configuração de permissões no GitHub.\n"
                : "# Security Policy\n\nDo not publish exploitable details in public issues. Contact maintainers privately with the affected version, impact and reproduction steps. Keep dependencies updated, review alerts and run the test suite before merging. Configure branch protection, required reviews, 2FA and private security contacts directly in GitHub settings.\n\nThe included pipeline runs secret scanning, CodeQL, Trivy and generates a CycloneDX SBOM. Its presence does not replace human review, penetration testing or GitHub permission configuration.\n");
    }

    private static void webauthn(String p, Path root, boolean pt) throws IOException {
        String basePackage = p + ".modules.webauthn";
        Path base = root.resolve("src/main/java").resolve(basePackage.replace('.', '/'));
        write(base.resolve("WebAuthnCredential.java"), """
                package %s;
                import jakarta.persistence.Column;
                import jakarta.persistence.Entity;
                import jakarta.persistence.Id;
                import jakarta.persistence.Lob;
                import jakarta.persistence.Table;
                import jakarta.persistence.Version;
                import java.time.Instant;
                /** Credential material is sensitive; store public-key material only and encrypt metadata where appropriate. */
                @Entity
                @Table(name = "webauthn_credentials")
                public class WebAuthnCredential {
                    @Id
                    @Column(nullable = false, length = 2048)
                    private String credentialId;
                    @Column(nullable = false, length = 120)
                    private String subjectId;
                    @Lob
                    @Column(name = "public_key_cose", nullable = false)
                    private byte[] publicKeyCose;
                    @Column(name = "sign_count", nullable = false)
                    private long signCount;
                    @Version
                    private long version;
                    @Column(nullable = false)
                    private Instant createdAt = Instant.now();
                    protected WebAuthnCredential() { }
                    public WebAuthnCredential(String credentialId, String subjectId, byte[] publicKeyCose, long signCount) {
                        if (credentialId == null || credentialId.isBlank() || subjectId == null || subjectId.isBlank()
                                || publicKeyCose == null || publicKeyCose.length == 0 || signCount < 0) {
                            throw new IllegalArgumentException("Invalid WebAuthn credential data");
                        }
                        this.credentialId = credentialId;
                        this.subjectId = subjectId;
                        this.publicKeyCose = publicKeyCose.clone();
                        this.signCount = signCount;
                    }
                    public String getCredentialId() { return credentialId; }
                    public String getSubjectId() { return subjectId; }
                    public byte[] getPublicKeyCose() { return publicKeyCose == null ? null : publicKeyCose.clone(); }
                    public long getSignCount() { return signCount; }
                    public long getVersion() { return version; }
                    public Instant getCreatedAt() { return createdAt; }
                }
                """.formatted(basePackage));
        write(base.resolve("WebAuthnCredentialRepository.java"), """
                package %s;
                import org.springframework.data.jpa.repository.JpaRepository;
                /** Spring Data repository methods remain in English by framework convention. */
                public interface WebAuthnCredentialRepository extends JpaRepository<WebAuthnCredential, String> { }
                """.formatted(basePackage));
        write(base.resolve("WebAuthnChallengeStore.java"), """
                package %s;
                import java.time.Duration;
                import java.util.Optional;
                /** Implement as a one-time, short-lived store (prefer Redis) and consume challenges atomically. */
                public interface WebAuthnChallengeStore {
                    void %s(String challengeId, String subjectId, byte[] challenge, Duration ttl);
                    Optional<byte[]> %s(String challengeId, String subjectId);
                }
                """.formatted(basePackage, pt ? "guardarDesafio" : "storeChallenge", pt ? "consumirDesafio" : "consumeChallenge"));
    }

    private static void ssrf(String p, Path root, boolean pt) throws IOException {
        String basePackage = p + ".modules.outbound";
        Path base = root.resolve("src/main/java").resolve(basePackage.replace('.', '/'));
        write(base.resolve("OutboundHostPolicy.java"), """
                package %s;
                import java.net.URI;
                import java.util.Set;
                /** Exact hostname allowlist only; add DNS/IP-range pinning and redirect validation before production use. */
                public final class OutboundHostPolicy {
                    private final Set<String> allowedHosts;
                    public OutboundHostPolicy(Set<String> allowedHosts) { this.allowedHosts = Set.copyOf(allowedHosts); }
                    public boolean %s(URI uri) {
                        if (uri == null || uri.getHost() == null || !"https".equalsIgnoreCase(uri.getScheme())) return false;
                        return allowedHosts.contains(uri.getHost().toLowerCase(java.util.Locale.ROOT));
                    }
                }
                """.formatted(basePackage, pt ? "permitirDestino" : "isAllowed"));
    }

    private static void breach(String p, Path root, boolean pt) throws IOException {
        String basePackage = p + ".modules.password";
        Path base = root.resolve("src/main/java").resolve(basePackage.replace('.', '/'));
        write(base.resolve("PasswordBreachChecker.java"), """
                package %s;
                /** Integrate a vetted breach-check provider; never send or log plaintext passwords. */
                public interface PasswordBreachChecker { boolean %s(char[] password); }
                """.formatted(basePackage, pt ? "foiExposta" : "isCompromised"));
    }

    private static void encryption(String p, Path root, boolean pt) throws IOException {
        String basePackage = p + ".modules.encryption";
        Path base = root.resolve("src/main/java").resolve(basePackage.replace('.', '/'));
        write(base.resolve("FieldEncryptionProvider.java"), """
                package %s;
                /** Back this contract with authenticated encryption and a KMS/Vault-managed envelope key. */
                public interface FieldEncryptionProvider {
                    byte[] %s(byte[] plaintext);
                    byte[] %s(byte[] ciphertext);
                }
                """.formatted(basePackage, pt ? "cifrar" : "encrypt", pt ? "decifrar" : "decrypt"));
    }

    private static String moduleGuide(String module, boolean pt) {
        String common = pt
                ? "Este módulo é um ponto de partida. Revê o contrato, adiciona testes de integração e configura o fornecedor antes de o utilizar em produção. O scaffold não é uma certificação de segurança."
                : "This module is a starting point. Review the contract, add integration tests and configure the provider before production use. A scaffold is not a security certification.";
        String detail = switch (module) {
            case "payments" -> pt ? "O endpoint exige autenticação e Idempotency-Key; reserva atomicamente uma chave SHA-256 associada ao utilizador antes de chamar o gateway. O gateway predefinido falha de forma segura; implementa o adapter do fornecedor, reconciliação server-to-server e confirmação assinada." : "The endpoint requires authentication and Idempotency-Key; it atomically reserves a SHA-256 key scoped to the authenticated subject before calling the gateway. The default gateway fails safely; implement the provider adapter, server-to-server reconciliation and signed confirmation.";
            case "webhooks" -> pt ? "Valida HMAC-SHA256 e uma janela temporal de cinco minutos; exige X-Webhook-Event-Id e guarda esse ID e o hash do payload com chave única. O processamento específico do fornecedor e a reconciliação continuam a exigir integração." : "Validates HMAC-SHA256 and a five-minute timestamp window; requires X-Webhook-Event-Id and stores its ID and payload hash under a unique key. Provider-specific event processing and reconciliation still require integration.";
            case "secure-uploads" -> pt ? "O limite de tamanho é apenas um controlo inicial. Acrescenta detecção MIME pelo conteúdo, armazenamento fora do webroot, nomes aleatórios e antivírus." : "The size limit is an initial control only. Add content-based MIME detection, storage outside the webroot, random names and antivirus.";
            case "ssrf-protection" -> pt ? "A allowlist não bloqueia DNS rebinding, IPs privados ou redirects. Resolve e valida todos os IPs, fixa o destino e revalida cada redirect." : "The allowlist does not stop DNS rebinding, private IPs or redirects. Resolve and validate all IPs, pin the destination and revalidate each redirect.";
            case "mfa-totp" -> pt ? "O contrato não implementa TOTP. Acrescenta provisionamento seguro, janela anti-replay, recovery codes e enforcement em operações sensíveis." : "The contract does not implement TOTP. Add secure provisioning, replay protection, recovery codes and enforcement for sensitive actions.";
            case "field-encryption" -> pt ? "Não guardes a chave no código ou em application.yml. Usa envelope encryption, KMS/Vault, rotação e versionamento." : "Do not store keys in code or application.yml. Use envelope encryption, KMS/Vault, rotation and key versioning.";
            case "password-breach-check" -> pt ? "Liga um fornecedor com modelo de privacidade adequado; nunca transmitas a password em texto claro sem um protocolo seguro." : "Connect a provider with an appropriate privacy model; never transmit plaintext passwords without a privacy-preserving protocol.";
            case "idempotency" -> pt ? "A reserva usa uma inserção atómica protegida por chave primária única e só guarda um hash SHA-256 namespaced da chave. Em pagamentos, o namespace inclui o utilizador autenticado. Antes de produção, acrescenta expiração/retention, fingerprint do pedido e replay da resposta original." : "Reservation uses an atomic insert protected by a unique primary key and stores only a namespaced SHA-256 key digest. For payments, the namespace includes the authenticated subject. Before production, add expiry/retention, request fingerprinting and replay of the original response.";
            case "notifications" -> pt ? "O adapter actual apenas confirma a chamada sem conteúdo. Substitui-o por email/SMS/WhatsApp e aplica retry, quotas e redacção." : "The current adapter only acknowledges the call without content. Replace it with email/SMS/WhatsApp and add retries, quotas and redaction.";
            case "audit" -> pt ? "O adapter usa logs estruturados. Envia-os para armazenamento centralizado e imutável e define alertas e retenção." : "The adapter uses structured logs. Forward them to centralized immutable storage and define alerts and retention.";
            default -> pt ? "Actuator já faz parte das dependências base. Configura métricas, health probes, dashboards, alertas e controlo de acesso." : "Actuator is already part of the base dependencies. Configure metrics, health probes, dashboards, alerts and access control.";
        };
        return "# " + module + "\n\n" + detail + "\n\n" + common + "\n";
    }

    private static void write(Path file, String content) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content.stripLeading());
    }
}
