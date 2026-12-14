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
        boolean jackson3 = config.springBootVersion() != null
                && config.springBootVersion().startsWith("4.");
        normalizeMavenWrapperDistribution(root);
        if (config.selectedModules().contains("payments")) addJsonStarterDependency(root);
        for (String module : config.selectedModules()) {
            write(root.resolve("docs/modules/" + module.toUpperCase(java.util.Locale.ROOT) + ".md"), moduleGuide(module, pt));
            switch (module) {
                case "payments" -> payments(p, root, pt, jackson3);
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

    private static void payments(String p, Path root, boolean pt, boolean jackson3) throws IOException {
        String basePackage = p + ".modules.payments";
        Path base = root.resolve("src/main/java").resolve(basePackage.replace('.', '/'));
        String initiate = pt ? "iniciarPagamento" : "initiatePayment";
        String find = pt ? "localizarPorChaveIdempotencia" : "findByProviderIdempotencyKey";
        String create = pt ? "criarPagamento" : "createPayment";
        String claim = pt ? "reivindicar" : "claim";
        String markSucceeded = pt ? "marcarSucesso" : "markSucceeded";
        String markFailed = pt ? "marcarFalha" : "markFailed";
        String stableKey = pt ? "chaveEstavel" : "stableProviderKey";
        String fingerprintMethod = pt ? "impressaoDigital" : "fingerprint";
        write(base.resolve("domain/PaymentRequest.java"), """
                package %1$s.domain;
                import jakarta.validation.constraints.NotBlank;
                import jakarta.validation.constraints.NotNull;
                import jakarta.validation.constraints.Pattern;
                import jakarta.validation.constraints.Positive;
                import jakarta.validation.constraints.Size;
                import java.math.BigDecimal;

                public record PaymentRequest(
                    @NotBlank @Size(max = 100) String orderReference,
                    @NotNull @Positive BigDecimal amount,
                    @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency,
                    @Size(max = 15) @Pattern(regexp = "^$|^[0-9]{9,15}$") String phoneNumber) {
                    /** Compatibility constructor for gateways that do not need a phone number. */
                    public PaymentRequest(String orderReference, BigDecimal amount, String currency) {
                        this(orderReference, amount, currency, "");
                    }
                }
                """.formatted(basePackage));
        write(base.resolve("domain/PaymentResult.java"), """
                package %1$s.domain;
                import java.time.Instant;
                /** PENDING is not proof that money was received. */
                public record PaymentResult(String reference, String status, Instant createdAt) { }
                """.formatted(basePackage));
        write(base.resolve("domain/PaymentGatewayException.java"), """
                package %1$s.domain;

                /**
                 * Gateway failure classification. UNKNOWN means the provider may already
                 * have accepted the payment; callers must reconcile instead of retrying
                 * blindly. RETRYABLE is a definitive refusal that is safe to retry with
                 * the same idempotency key. PERMANENT must never be retried as-is.
                 */
                public class PaymentGatewayException extends RuntimeException {
                    public enum Kind { RETRYABLE, PERMANENT, UNKNOWN }

                    private final Kind kind;

                    public PaymentGatewayException(Kind kind, String message) {
                        super(message);
                        this.kind = kind;
                    }

                    public Kind getKind() { return kind; }
                }
                """.formatted(basePackage));
        write(base.resolve("application/PaymentGateway.java"), """
                package %1$s.application;
                import %2$s.domain.PaymentGatewayException;
                import %2$s.domain.PaymentRequest;
                import %2$s.domain.PaymentResult;
                import java.math.BigDecimal;
                import java.util.Optional;
                /**
                 * %5$s
                 * The adapter must forward {@code providerIdempotencyKey} to the provider
                 * unchanged on every retry so the provider can deduplicate attempts.
                 * Do not initiate another charge when the provider result is uncertain.
                 */
                public interface PaymentGateway {
                    record ProviderCharge(String id, String merchantTransactionId,
                                          BigDecimal amount, String currency, String status) { }

                    PaymentResult %3$s(PaymentRequest request, String providerIdempotencyKey);

                    /** Stable provider transaction reference persisted before the outbound charge. */
                    default String providerTransactionId(String providerIdempotencyKey) { return null; }

                    default Optional<PaymentResult> %4$s(String providerIdempotencyKey) {
                        return Optional.empty();
                    }

                    /** Fetch authoritative transaction information for webhook reconciliation. */
                    default Optional<ProviderCharge> findByProviderReference(String providerReference) {
                        return Optional.empty();
                    }
                }
                """.formatted(basePackage, basePackage, initiate, find,
                pt ? "Porta do fornecedor: implementa um adapter para o gateway de pagamento escolhido."
                        : "Provider port: implement an adapter for the chosen payment gateway."));
        write(base.resolve("application/PaymentService.java"), """
                package %1$s.application;
                import %2$s.domain.PaymentGatewayException;
                import %2$s.domain.PaymentRequest;
                import %2$s.domain.PaymentResult;
                import %3$s.modules.idempotency.IdempotencyService;
                import %3$s.modules.idempotency.IdempotencyStatus;
                import java.nio.charset.StandardCharsets;
                import java.security.MessageDigest;
                import java.security.NoSuchAlgorithmException;
                import org.springframework.http.HttpStatus;
                import org.springframework.stereotype.Service;
                import org.springframework.transaction.annotation.Transactional;
                import org.springframework.web.server.ResponseStatusException;
                @Service
                public class PaymentService {
                    private final PaymentGateway gateway;
                    private final IdempotencyService idempotency;
                    public PaymentService(PaymentGateway gateway, IdempotencyService idempotency) {
                        this.gateway = gateway;
                        this.idempotency = idempotency;
                    }
                    /**
                     * Idempotency lifecycle: claim the key with the request fingerprint,
                     * charge the gateway once with a stable provider key, then record the
                     * outcome. SUCCEEDED responses replay without another gateway call;
                     * RETRYABLE_FAILURE may be claimed again; UNKNOWN is reconciled via
                     * the gateway lookup and is never blindly re-charged.
                     */
                    public PaymentResult %4$s(PaymentRequest request, String authenticatedSubject, String idempotencyKey) {
                        if (authenticatedSubject == null || authenticatedSubject.isBlank()) {
                            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
                        }
                        String namespace = "payments:" + authenticatedSubject;
                        String fingerprint = %8$s(request);
                        IdempotencyService.Claim claim = idempotency.%5$s(namespace, idempotencyKey, fingerprint);
                        switch (claim.outcome()) {
                            case CLAIMED -> { }
                            case REPLAY_SUCCEEDED -> {
                                return new PaymentResult(claim.providerReference(), claim.responseStatus(), claim.createdAt());
                            }
                            case FINGERPRINT_CONFLICT -> throw new ResponseStatusException(
                                    HttpStatus.CONFLICT, "%9$s");
                            case IN_PROGRESS -> throw new ResponseStatusException(
                                    HttpStatus.CONFLICT, "%10$s");
                            case PERMANENT_FAILURE -> throw new ResponseStatusException(
                                    HttpStatus.UNPROCESSABLE_ENTITY, "%11$s");
                            case UNKNOWN_OUTCOME -> {
                                String providerKey = idempotency.%7$s(namespace, idempotencyKey);
                                var found = gateway.%12$s(providerKey);
                                if (found.isPresent()) {
                                    idempotency.%13$s(namespace, idempotencyKey,
                                            found.get().reference(), found.get().status());
                                    return found.get();
                                }
                                throw new ResponseStatusException(
                                        HttpStatus.SERVICE_UNAVAILABLE, "%14$s");
                            }
                            default -> throw new IllegalStateException("Unhandled idempotency claim outcome: " + claim.outcome());
                        }
                        String providerKey = idempotency.%7$s(namespace, idempotencyKey);
                        String providerTransactionId = gateway.providerTransactionId(providerKey);
                        if (providerTransactionId != null && !providerTransactionId.isBlank()
                                && !idempotency.bindProviderTransactionId(namespace, idempotencyKey, providerTransactionId)) {
                            throw new IllegalStateException("Could not bind provider transaction ID to idempotency claim");
                        }
                        try {
                            PaymentResult result = gateway.%15$s(request, providerKey);
                            if ("PENDING".equalsIgnoreCase(result.status())) {
                                idempotency.%16$s(namespace, idempotencyKey, IdempotencyStatus.UNKNOWN);
                            } else if ("FAILED".equalsIgnoreCase(result.status())) {
                                idempotency.%16$s(namespace, idempotencyKey, IdempotencyStatus.PERMANENT_FAILURE);
                            } else {
                                idempotency.%13$s(namespace, idempotencyKey, result.reference(), result.status());
                            }
                            return result;
                        } catch (PaymentGatewayException ex) {
                            if (ex.getKind() == PaymentGatewayException.Kind.RETRYABLE) {
                                idempotency.%16$s(namespace, idempotencyKey, IdempotencyStatus.RETRYABLE_FAILURE);
                                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "%17$s");
                            }
                            if (ex.getKind() == PaymentGatewayException.Kind.PERMANENT) {
                                idempotency.%16$s(namespace, idempotencyKey, IdempotencyStatus.PERMANENT_FAILURE);
                                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "%11$s");
                            }
                            idempotency.%16$s(namespace, idempotencyKey, IdempotencyStatus.UNKNOWN);
                            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "%14$s");
                        } catch (RuntimeException ex) {
                            idempotency.%16$s(namespace, idempotencyKey, IdempotencyStatus.UNKNOWN);
                            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "%14$s");
                        }
                    }
                    private static String %8$s(PaymentRequest request) {
                        String material = request.orderReference() + "|"
                                + request.amount().stripTrailingZeros().toPlainString() + "|"
                                + request.currency() + "|"
                                + (request.phoneNumber() == null ? "" : request.phoneNumber());
                        return sha256Hex(material);
                    }
                    private static String sha256Hex(String value) {
                        try {
                            byte[] digest = MessageDigest.getInstance("SHA-256")
                                    .digest(value.getBytes(StandardCharsets.UTF_8));
                            return java.util.HexFormat.of().formatHex(digest);
                        } catch (NoSuchAlgorithmException impossible) {
                            throw new IllegalStateException("SHA-256 is unavailable", impossible);
                        }
                    }
                }
                """.formatted(basePackage, basePackage, p, create, claim, markSucceeded, stableKey,
                fingerprintMethod,
                pt ? "Chave de idempotência já utilizada com um pedido diferente" : "Idempotency key already used with a different request",
                pt ? "Pagamento já em curso para esta chave de idempotência" : "Payment already in progress for this idempotency key",
                pt ? "Pagamento falhou de forma permanente para esta chave de idempotência" : "Payment permanently failed for this idempotency key",
                find, markSucceeded,
                pt ? "Resultado do pagamento desconhecido; reconciliação necessária antes de nova tentativa" : "Payment outcome unknown; reconciliation is required before retrying",
                initiate, markFailed,
                pt ? "Gateway recusou de forma retentável; tenta novamente com a mesma chave" : "Gateway returned a retryable failure; retry with the same key"));
        write(base.resolve("infrastructure/UnconfiguredPaymentGateway.java"), """
                package %1$s.infrastructure;
                import %2$s.application.PaymentGateway;
                import %2$s.domain.PaymentGatewayException;
                import %2$s.domain.PaymentRequest;
                import %2$s.domain.PaymentResult;
                import org.springframework.stereotype.Component;
                /** Safe default: never reports a payment as successful without a provider integration. */
                @Component
                public class UnconfiguredPaymentGateway implements PaymentGateway {
                    @Override public PaymentResult %3$s(PaymentRequest request, String providerIdempotencyKey) {
                        throw new PaymentGatewayException(PaymentGatewayException.Kind.RETRYABLE,
                                "Configure a real payment provider adapter before accepting payments.");
                    }
                }
                """.formatted(basePackage, basePackage, initiate));
        appyPay(basePackage, root, pt, jackson3);
        write(base.resolve("api/PaymentController.java"), """
                package %1$s.api;
                import %2$s.application.PaymentService;
                import %2$s.domain.PaymentRequest;
                import %2$s.domain.PaymentResult;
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
                    public ResponseEntity<PaymentResult> %3$s(
                            @RequestHeader("Idempotency-Key") String idempotencyKey,
                            @Valid @RequestBody PaymentRequest request,
                            Principal principal) {
                        if (principal == null || principal.getName() == null || principal.getName().isBlank()) {
                            return ResponseEntity.status(401).build();
                        }
                        return ResponseEntity.accepted().body(service.%4$s(request, principal.getName(), idempotencyKey));
                    }
                }
                """.formatted(basePackage, basePackage, pt ? "criar" : "create", create));
        paymentsTest(p, root, pt, create, initiate, find, claim, stableKey);
    }

    private static void appyPay(String basePackage, Path root, boolean pt, boolean jackson3) throws IOException {
        Path main = root.resolve("src/main/java").resolve(basePackage.replace('.', '/'));
        Path infrastructure = main.resolve("infrastructure");
        Path api = main.resolve("api");

        write(infrastructure.resolve("AppyPayPaymentGateway.java"), """
                package %1$s.infrastructure;

                import %1$s.application.PaymentGateway;
                import %1$s.domain.PaymentGatewayException;
                import %1$s.domain.PaymentRequest;
                import %1$s.domain.PaymentResult;
                import com.fasterxml.jackson.databind.JsonNode;
                import com.fasterxml.jackson.databind.ObjectMapper;
                import java.io.IOException;
                import java.math.BigDecimal;
                import java.net.URI;
                import java.net.URLEncoder;
                import java.net.http.HttpClient;
                import java.net.http.HttpRequest;
                import java.net.http.HttpResponse;
                import java.nio.charset.StandardCharsets;
                import java.security.MessageDigest;
                import java.security.NoSuchAlgorithmException;
                import java.time.Duration;
                import java.time.Instant;
                import java.util.HexFormat;
                import java.util.LinkedHashMap;
                import java.util.Map;
                import java.util.Optional;
                import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
                import org.springframework.context.annotation.Primary;
                import org.springframework.core.env.Environment;
                import org.springframework.stereotype.Component;

                /**
                 * Optional AppyPay GPO adapter for Angola.
                 * Sandbox is the default. Live payments require merchant credentials,
                 * an approved GPO payment method and production endpoints from AppyPay.
                 */
                @Component
                @Primary
                @ConditionalOnProperty(prefix = "jinit.payments", name = "provider", havingValue = "appypay")
                public class AppyPayPaymentGateway implements PaymentGateway {
                    private static final Duration TIMEOUT = Duration.ofSeconds(15);
                    private static final String SANDBOX_AUTH =
                            "https://login.microsoftonline.com/appypaydev.onmicrosoft.com/oauth2/token";
                    private static final String SANDBOX_API = "https://gwy-api-tst.appypay.co.ao/v2.0";
                    private static final String SANDBOX_RESOURCE = "2aed7612-de64-46b5-9e59-1f48f8902d14";

                    private final HttpClient http = HttpClient.newBuilder()
                            .connectTimeout(TIMEOUT).followRedirects(HttpClient.Redirect.NEVER).build();
                    private final ObjectMapper json;
                    private final URI authUri;
                    private final URI apiBase;
                    private final String clientId;
                    private final String clientSecret;
                    private final String resource;
                    private final String paymentMethod;
                    private volatile CachedToken cachedToken;

                    private record CachedToken(String value, Instant expiresAt) { }

                    public AppyPayPaymentGateway(Environment env, ObjectMapper json) {
                        this.json = json;
                        this.authUri = validateAuthUri(env.getProperty("JINIT_APPYPAY_AUTH_URL", SANDBOX_AUTH));
                        this.apiBase = validateApiUri(env.getProperty("JINIT_APPYPAY_API_BASE_URL", SANDBOX_API));
                        this.clientId = env.getProperty("JINIT_APPYPAY_CLIENT_ID", "");
                        this.clientSecret = env.getProperty("JINIT_APPYPAY_CLIENT_SECRET", "");
                        this.resource = env.getProperty("JINIT_APPYPAY_RESOURCE", SANDBOX_RESOURCE);
                        this.paymentMethod = env.getProperty("JINIT_APPYPAY_PAYMENT_METHOD", "");
                    }

                    @Override
                    public String providerTransactionId(String providerIdempotencyKey) {
                        return transactionIdFor(providerIdempotencyKey);
                    }

                    static String transactionIdFor(String providerIdempotencyKey) {
                        if (providerIdempotencyKey == null || providerIdempotencyKey.isBlank()) {
                            throw new IllegalArgumentException("provider idempotency key is required");
                        }
                        try {
                            return HexFormat.of().withUpperCase().formatHex(MessageDigest.getInstance("SHA-256")
                                    .digest(providerIdempotencyKey.getBytes(StandardCharsets.UTF_8))).substring(0, 15);
                        } catch (NoSuchAlgorithmException impossible) {
                            throw new IllegalStateException("SHA-256 is unavailable", impossible);
                        }
                    }

                    @Override
                    public PaymentResult initiatePayment(PaymentRequest request, String providerIdempotencyKey) {
                        validateRequest(request);
                        String merchantTransactionId = transactionIdFor(providerIdempotencyKey);
                        Map<String, Object> body = new LinkedHashMap<>();
                        body.put("amount", request.amount());
                        body.put("currency", "AOA");
                        body.put("description", safeDescription(request.orderReference()));
                        body.put("merchantTransactionId", merchantTransactionId);
                        body.put("paymentMethod", paymentMethod);
                        body.put("paymentInfo", Map.of("phoneNumber", request.phoneNumber()));

                        try {
                            HttpRequest httpRequest = HttpRequest.newBuilder(apiUri("charges"))
                                    .timeout(TIMEOUT)
                                    .header("Authorization", "Bearer " + accessToken())
                                    .header("Accept", "application/json")
                                    .header("Content-Type", "application/json")
                                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                                    .build();
                            HttpResponse<String> response = http.send(httpRequest, HttpResponse.BodyHandlers.ofString());
                            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                                throw classify(response.statusCode(), true);
                            }
                            JsonNode charge = json.readTree(response.body());
                            String id = charge.path("id").asText("");
                            if (id.isBlank()) {
                                throw new PaymentGatewayException(PaymentGatewayException.Kind.UNKNOWN,
                                        "AppyPay did not return a charge ID; reconcile before retrying.");
                            }
                            return new PaymentResult(id, normalizeStatus(charge.path("responseStatus")), Instant.now());
                        } catch (PaymentGatewayException failure) {
                            throw failure;
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            throw new PaymentGatewayException(PaymentGatewayException.Kind.UNKNOWN,
                                    "AppyPay charge outcome is uncertain; reconcile before retrying.");
                        } catch (IOException failure) {
                            throw new PaymentGatewayException(PaymentGatewayException.Kind.UNKNOWN,
                                    "AppyPay charge outcome is uncertain; reconcile before retrying.");
                        }
                    }

                    @Override
                    public Optional<ProviderCharge> findByProviderReference(String providerReference) {
                        if (providerReference == null || !providerReference.matches("[A-Za-z0-9-]{16,80}")) {
                            return Optional.empty();
                        }
                        try {
                            HttpRequest request = HttpRequest.newBuilder(apiUri("charges/" + providerReference))
                                    .timeout(TIMEOUT)
                                    .header("Authorization", "Bearer " + accessToken())
                                    .header("Accept", "application/json").GET().build();
                            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
                            if (response.statusCode() == 404) return Optional.empty();
                            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                                throw classify(response.statusCode(), false);
                            }
                            JsonNode charge = json.readTree(response.body());
                            String id = charge.path("id").asText("");
                            String merchantId = charge.path("merchantTransactionId").asText("");
                            JsonNode amount = charge.path("amount");
                            if (id.isBlank() || merchantId.isBlank() || !amount.isNumber()) {
                                throw new PaymentGatewayException(PaymentGatewayException.Kind.UNKNOWN,
                                        "AppyPay transaction lookup returned incomplete data.");
                            }
                            return Optional.of(new ProviderCharge(id, merchantId, amount.decimalValue(),
                                    charge.path("currency").asText("AOA"),
                                    normalizeStatus(charge.path("responseStatus"))));
                        } catch (PaymentGatewayException failure) {
                            throw failure;
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            throw new PaymentGatewayException(PaymentGatewayException.Kind.RETRYABLE,
                                    "AppyPay transaction lookup was interrupted.");
                        } catch (IOException failure) {
                            throw new PaymentGatewayException(PaymentGatewayException.Kind.RETRYABLE,
                                    "AppyPay transaction lookup is temporarily unavailable.");
                        }
                    }

                    synchronized String accessToken() {
                        Instant now = Instant.now();
                        if (cachedToken != null && now.plusSeconds(60).isBefore(cachedToken.expiresAt())) {
                            return cachedToken.value();
                        }
                        if (clientId.isBlank() || clientSecret.isBlank() || resource.isBlank()) {
                            throw new PaymentGatewayException(PaymentGatewayException.Kind.PERMANENT,
                                    "AppyPay OAuth credentials are not configured.");
                        }
                        String form = "grant_type=client_credentials"
                                + "&client_id=" + encode(clientId)
                                + "&client_secret=" + encode(clientSecret)
                                + "&resource=" + encode(resource);
                        HttpRequest request = HttpRequest.newBuilder(authUri).timeout(TIMEOUT)
                                .header("Content-Type", "application/x-www-form-urlencoded")
                                .header("Accept", "application/json")
                                .POST(HttpRequest.BodyPublishers.ofString(form)).build();
                        try {
                            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
                            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                                throw classify(response.statusCode(), false);
                            }
                            JsonNode token = json.readTree(response.body());
                            String value = token.path("access_token").asText("");
                            long expiresIn = token.path("expires_in").asLong(0);
                            if (value.isBlank() || expiresIn < 60) {
                                throw new PaymentGatewayException(PaymentGatewayException.Kind.PERMANENT,
                                        "AppyPay OAuth response did not contain a valid token.");
                            }
                            cachedToken = new CachedToken(value, now.plusSeconds(expiresIn));
                            return value;
                        } catch (PaymentGatewayException failure) {
                            throw failure;
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            throw new PaymentGatewayException(PaymentGatewayException.Kind.RETRYABLE,
                                    "AppyPay authentication was interrupted.");
                        } catch (IOException failure) {
                            throw new PaymentGatewayException(PaymentGatewayException.Kind.RETRYABLE,
                                    "AppyPay authentication is temporarily unavailable.");
                        }
                    }

                    static String normalizeStatus(JsonNode responseStatus) {
                        if (responseStatus == null || responseStatus.isMissingNode()) return "PENDING";
                        int code = responseStatus.path("code").asInt(-1);
                        String status = responseStatus.path("status").asText("").toUpperCase(java.util.Locale.ROOT);
                        if (code == 101 || status.contains("PENDING") || status.contains("PROCESS")) return "PENDING";
                        if (status.contains("FAIL") || status.contains("REJECT") || status.contains("CANCEL")) return "FAILED";
                        return responseStatus.path("successful").asBoolean(false) ? "PAID" : "FAILED";
                    }

                    private void validateRequest(PaymentRequest request) {
                        if (request == null || request.amount() == null || request.amount().signum() <= 0
                                || !"AOA".equals(request.currency())) {
                            throw new PaymentGatewayException(PaymentGatewayException.Kind.PERMANENT,
                                    "AppyPay GPO requires a positive amount in AOA.");
                        }
                        if (request.phoneNumber() == null || !request.phoneNumber().matches("[0-9]{9,15}")) {
                            throw new PaymentGatewayException(PaymentGatewayException.Kind.PERMANENT,
                                    "A valid customer phone number is required for AppyPay GPO.");
                        }
                        if (!paymentMethod.matches("GPO_[A-Za-z0-9-]{8,100}")) {
                            throw new PaymentGatewayException(PaymentGatewayException.Kind.PERMANENT,
                                    "Configure a valid AppyPay GPO payment method ID.");
                        }
                    }

                    private URI apiUri(String path) {
                        return URI.create(apiBase.toString().replaceAll("/+$", "") + "/" + path);
                    }

                    private static URI validateAuthUri(String raw) {
                        URI uri = validateHttpsUri(raw);
                        if (!"login.microsoftonline.com".equalsIgnoreCase(uri.getHost())
                                || !uri.getPath().endsWith("/oauth2/token")) {
                            throw new IllegalArgumentException("AppyPay OAuth URL is not an approved endpoint.");
                        }
                        return uri;
                    }

                    private static URI validateApiUri(String raw) {
                        URI uri = validateHttpsUri(raw);
                        String host = uri.getHost().toLowerCase(java.util.Locale.ROOT);
                        if (!host.equals("gwy-api-tst.appypay.co.ao")
                                && !host.equals("gwy-api.appypay.co.ao")) {
                            throw new IllegalArgumentException("AppyPay API host is not allowlisted.");
                        }
                        if (!uri.getPath().replaceAll("/+$", "").endsWith("/v2.0")) {
                            throw new IllegalArgumentException("AppyPay API base path must end in /v2.0.");
                        }
                        return uri;
                    }

                    private static URI validateHttpsUri(String raw) {
                        URI uri = URI.create(raw);
                        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                                || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null
                                || (uri.getPort() != -1 && uri.getPort() != 443)) {
                            throw new IllegalArgumentException("AppyPay endpoints must be trusted HTTPS URLs.");
                        }
                        return uri;
                    }

                    private static PaymentGatewayException classify(int status, boolean chargeCreation) {
                        if (status == 408 || status == 409 || status >= 500) {
                            return new PaymentGatewayException(chargeCreation
                                    ? PaymentGatewayException.Kind.UNKNOWN : PaymentGatewayException.Kind.RETRYABLE,
                                    "AppyPay returned an uncertain server response (HTTP " + status + ").");
                        }
                        if (status == 429) {
                            return new PaymentGatewayException(PaymentGatewayException.Kind.RETRYABLE,
                                    "AppyPay rate limit reached; retry with the same key.");
                        }
                        return new PaymentGatewayException(PaymentGatewayException.Kind.PERMANENT,
                                "AppyPay rejected the request (HTTP " + status + ").");
                    }

                    private static String safeDescription(String value) {
                        String safe = value == null ? "Payment" : value.replaceAll("[^A-Za-z0-9 ]", " ").strip();
                        if (safe.isBlank()) safe = "Payment";
                        return safe.length() > 50 ? safe.substring(0, 50) : safe;
                    }

                    private static String encode(String value) {
                        return URLEncoder.encode(value, StandardCharsets.UTF_8);
                    }
                }
                """.formatted(basePackage));

        write(api.resolve("AppyPayWebhookController.java"), """
                package %1$s.api;

                import %1$s.application.PaymentGateway;
                import %1$s.domain.PaymentGatewayException;
                import %1$s.infrastructure.AppyPayPaymentGateway;
                import %2$s.modules.idempotency.IdempotencyService;
                import com.fasterxml.jackson.databind.JsonNode;
                import com.fasterxml.jackson.databind.ObjectMapper;
                import jakarta.servlet.http.HttpServletRequest;
                import java.io.ByteArrayOutputStream;
                import java.io.IOException;
                import java.io.InputStream;
                import java.math.BigDecimal;
                import java.nio.ByteBuffer;
                import java.nio.charset.CodingErrorAction;
                import java.nio.charset.StandardCharsets;
                import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
                import org.springframework.http.HttpStatus;
                import org.springframework.http.ResponseEntity;
                import org.springframework.web.bind.annotation.PostMapping;
                import org.springframework.web.bind.annotation.RequestMapping;
                import org.springframework.web.bind.annotation.RestController;

                /**
                 * The callback is only a wake-up signal. It is not trusted as proof of payment:
                 * this endpoint fetches the charge from AppyPay and compares transaction ID,
                 * amount and currency before changing the local idempotency record.
                 */
                @RestController
                @RequestMapping("/api/webhooks/appypay")
                @ConditionalOnProperty(prefix = "jinit.payments", name = "provider", havingValue = "appypay")
                public class AppyPayWebhookController {
                    private static final int MAX_BODY_BYTES = 1_000_000;
                    private final AppyPayPaymentGateway gateway;
                    private final IdempotencyService idempotency;
                    private final ObjectMapper json;

                    public AppyPayWebhookController(AppyPayPaymentGateway gateway,
                            IdempotencyService idempotency, ObjectMapper json) {
                        this.gateway = gateway;
                        this.idempotency = idempotency;
                        this.json = json;
                    }

                    @PostMapping
                    public ResponseEntity<Void> receive(HttpServletRequest request) {
                        if (request.getContentLengthLong() > MAX_BODY_BYTES) {
                            return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).build();
                        }
                        final String payload;
                        try {
                            byte[] bytes = readLimited(request.getInputStream());
                            payload = StandardCharsets.UTF_8.newDecoder()
                                    .onMalformedInput(CodingErrorAction.REPORT)
                                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                                    .decode(ByteBuffer.wrap(bytes)).toString();
                        } catch (PayloadTooLargeException excessive) {
                            return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).build();
                        } catch (Exception invalidBody) {
                            return ResponseEntity.badRequest().build();
                        }

                        final JsonNode callback;
                        try {
                            callback = json.readTree(payload);
                        } catch (Exception invalidJson) {
                            return ResponseEntity.badRequest().build();
                        }
                        String chargeId = callback.path("id").asText("");
                        String transactionId = callback.path("merchantTransactionId").asText("");
                        JsonNode callbackAmountNode = callback.path("amount");
                        if (!chargeId.matches("[A-Za-z0-9-]{16,80}")
                                || !transactionId.matches("[A-Fa-f0-9]{15}")
                                || !callbackAmountNode.isNumber()) {
                            return ResponseEntity.badRequest().build();
                        }

                        final PaymentGateway.ProviderCharge verified;
                        try {
                            verified = gateway.findByProviderReference(chargeId).orElse(null);
                        } catch (PaymentGatewayException unavailable) {
                            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
                        }
                        if (verified == null) return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
                        BigDecimal callbackAmount = callbackAmountNode.decimalValue();
                        if (!chargeId.equals(verified.id())
                                || !transactionId.equalsIgnoreCase(verified.merchantTransactionId())
                                || callbackAmount.compareTo(verified.amount()) != 0
                                || !"AOA".equals(verified.currency())) {
                            return ResponseEntity.status(HttpStatus.CONFLICT).build();
                        }
                        if (!idempotency.reconcileProviderResult(transactionId, verified.id(), verified.status())) {
                            // Returning 503 asks the provider to retry if the charge raced
                            // the database commit or the correlation ID is unknown locally.
                            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
                        }
                        return ResponseEntity.ok().build();
                    }

                    private static byte[] readLimited(InputStream input) throws IOException, PayloadTooLargeException {
                        try (input; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                            byte[] buffer = new byte[8192];
                            int read;
                            int total = 0;
                            while ((read = input.read(buffer)) != -1) {
                                if (read == 0) continue;
                                total += read;
                                if (total > MAX_BODY_BYTES) throw new PayloadTooLargeException();
                                output.write(buffer, 0, read);
                            }
                            return output.toByteArray();
                        }
                    }

                    private static final class PayloadTooLargeException extends IOException {
                        private static final long serialVersionUID = 1L;
                    }
                }
                """.formatted(basePackage, basePackage.substring(0, basePackage.lastIndexOf(".modules.payments"))));

        write(root.resolve("src/test/java").resolve(basePackage.replace('.', '/'))
                .resolve("AppyPayPaymentGatewayContractTest.java"), """
                package %1$s.infrastructure;

                import static org.junit.jupiter.api.Assertions.assertEquals;
                import static org.junit.jupiter.api.Assertions.assertNotEquals;
                import static org.junit.jupiter.api.Assertions.assertTrue;
                import com.fasterxml.jackson.databind.ObjectMapper;
                import org.junit.jupiter.api.Test;

                class AppyPayPaymentGatewayContractTest {
                    @Test void providerTransactionIdIsStableAndFitsAppyPayLimit() {
                        String first = AppyPayPaymentGateway.transactionIdFor("stable-provider-key");
                        assertEquals(15, first.length());
                        assertTrue(first.matches("[A-F0-9]{15}"));
                        assertEquals(first, AppyPayPaymentGateway.transactionIdFor("stable-provider-key"));
                        assertNotEquals(first, AppyPayPaymentGateway.transactionIdFor("different-key"));
                    }

                    @Test void appyPayAcceptedCodeIsNotTreatedAsPaid() throws Exception {
                        ObjectMapper json = new ObjectMapper();
                        assertEquals("PENDING", AppyPayPaymentGateway.normalizeStatus(
                                json.readTree("{\\"successful\\":true,\\"code\\":101,\\"status\\":\\"Accepted\\"}")));
                    }

                    @Test void providerFailureIsTerminalAndSuccessIsPaid() throws Exception {
                        ObjectMapper json = new ObjectMapper();
                        assertEquals("FAILED", AppyPayPaymentGateway.normalizeStatus(
                                json.readTree("{\\"successful\\":false,\\"code\\":400,\\"status\\":\\"Rejected\\"}")));
                        assertEquals("PAID", AppyPayPaymentGateway.normalizeStatus(
                                json.readTree("{\\"successful\\":true,\\"code\\":200,\\"status\\":\\"Success\\"}")));
                    }
                }
                """.formatted(basePackage));

        Path gatewaySourceFile = infrastructure.resolve("AppyPayPaymentGateway.java");
        String gatewaySource = Files.readString(gatewaySourceFile);
        gatewaySource = gatewaySource.replace("initiatePayment(",
                pt ? "iniciarPagamento(" : "initiatePayment(");
        Files.writeString(gatewaySourceFile, gatewaySource);

        if (jackson3) {
            adaptJackson3(gatewaySourceFile);
            adaptJackson3(api.resolve("AppyPayWebhookController.java"));
            adaptJackson3(root.resolve("src/test/java").resolve(basePackage.replace('.', '/'))
                    .resolve("AppyPayPaymentGatewayContractTest.java"));
        }
    }

    /**
     * Ensure Jackson JSON APIs are available in generated projects for both Boot 3 and 4.
     * The Spring Initializr dependency catalogue does not expose a stable cross-version id
     * for this starter, so add its managed Spring Boot starter directly to the generated POM.
     */
    /**
     * Spring Initializr currently points some recent Maven wrapper versions at Maven
     * Central before the Apache binary archive is mirrored there. Prefer the canonical
     * Apache distribution CDN for official Maven archives, preserving the selected version.
     */
    private static void normalizeMavenWrapperDistribution(Path root) throws IOException {
        Path wrapperProperties = root.resolve(".mvn/wrapper/maven-wrapper.properties");
        if (!Files.isRegularFile(wrapperProperties)) return;

        String contents = Files.readString(wrapperProperties);
        // Maven Wrapper properties sometimes escape the colon in HTTPS URLs.
        String normalized = contents.replace("https\\://", "https://");
        java.util.regex.Matcher archive = java.util.regex.Pattern.compile(
                "(?m)^distributionUrl=https://repo\\.maven\\.apache\\.org/maven2/org/apache/maven/apache-maven/"
                + "(\\d+(?:\\.\\d+){1,2})/apache-maven-\\1-bin\\.(zip|tar\\.gz)$")
                .matcher(normalized);
        if (!archive.find()) return;

        String version = archive.group(1);
        String extension = archive.group(2);
        String filename = "apache-maven-" + version + "-bin." + extension;
        String canonicalUrl = "https://dlcdn.apache.org/maven/maven-3/" + version
                + "/binaries/" + filename;
        java.util.regex.Matcher line = java.util.regex.Pattern
                .compile("(?m)^distributionUrl=.*$")
                .matcher(normalized);
        if (!line.find()) return;
        normalized = line.replaceFirst(java.util.regex.Matcher.quoteReplacement("distributionUrl=" + canonicalUrl));
        Files.writeString(wrapperProperties, normalized);
    }

    private static void addJsonStarterDependency(Path root) throws IOException {
        Path pom = root.resolve("pom.xml");
        // Unit-level generator tests may render sources into a source-only temporary
        // directory. A real Initializr project has pom.xml and receives the starter.
        if (!Files.isRegularFile(pom)) return;
        String xml = Files.readString(pom);
        if (xml.contains("<artifactId>spring-boot-starter-json</artifactId>")) return;
        int dependenciesEnd = xml.lastIndexOf("</dependencies>");
        if (dependenciesEnd < 0) {
            throw new IOException("Generated pom.xml has no dependencies section; cannot add JSON support.");
        }
        String dependency = """
                        <dependency>
                            <groupId>org.springframework.boot</groupId>
                            <artifactId>spring-boot-starter-json</artifactId>
                        </dependency>
                """;
        xml = xml.substring(0, dependenciesEnd) + dependency + xml.substring(dependenciesEnd);
        Files.writeString(pom, xml);
    }

    /** Jackson 3 moved data-binding packages and uses an immutable JsonMapper builder. */
    private static void adaptJackson3(Path sourceFile) throws IOException {
        String source = Files.readString(sourceFile);
        source = source.replace("com.fasterxml.jackson.databind.JsonNode", "tools.jackson.databind.JsonNode")
                .replace("com.fasterxml.jackson.databind.ObjectMapper",
                        "tools.jackson.databind.json.JsonMapper")
                .replace("ObjectMapper", "JsonMapper")
                .replace("new JsonMapper()", "JsonMapper.builder().build()");
        Files.writeString(sourceFile, source);
    }

    private static void paymentsTest(String p, Path root, boolean pt, String create, String initiate,
                                     String find, String claim, String stableKey) throws IOException {
        String testBase = p + ".modules.payments";
        Path testDir = root.resolve("src/test/java").resolve(testBase.replace('.', '/'));
        String hashMethod = pt ? "hashDaChave" : "keyHash";
        write(testDir.resolve("PaymentIdempotencyTest.java"), """
                package %1$s;
                import static org.junit.jupiter.api.Assertions.assertEquals;
                import static org.junit.jupiter.api.Assertions.assertNotNull;
                import static org.junit.jupiter.api.Assertions.assertThrows;
                import static org.junit.jupiter.api.Assertions.assertTrue;
                import %2$s.application.PaymentGateway;
                import %2$s.application.PaymentService;
                import %2$s.domain.PaymentGatewayException;
                import %2$s.domain.PaymentRequest;
                import %2$s.domain.PaymentResult;
                import %3$s.modules.idempotency.IdempotencyRecord;
                import %3$s.modules.idempotency.IdempotencyRecordRepository;
                import %3$s.modules.idempotency.IdempotencyService;
                import %3$s.modules.idempotency.IdempotencyStatus;
                import java.lang.reflect.Proxy;
                import java.math.BigDecimal;
                import java.nio.charset.StandardCharsets;
                import java.security.MessageDigest;
                import java.time.Instant;
                import java.time.temporal.ChronoUnit;
                import java.util.Map;
                import java.util.Optional;
                import java.util.concurrent.ConcurrentHashMap;
                import java.util.concurrent.CountDownLatch;
                import java.util.concurrent.TimeUnit;
                import java.util.concurrent.atomic.AtomicInteger;
                import org.junit.jupiter.api.BeforeEach;
                import org.junit.jupiter.api.Test;
                import org.springframework.dao.DataIntegrityViolationException;
                import org.springframework.http.HttpStatus;
                import org.springframework.web.server.ResponseStatusException;

                /** Lifecycle tests with a controllable gateway; no provider is contacted. */
                class PaymentIdempotencyTest {
                    private static final String KEY = "a".repeat(32);
                    private static final String OTHER_KEY = "b".repeat(32);
                    private static final String SUBJECT = "user-1";

                    private final Map<String, IdempotencyRecord> store = new ConcurrentHashMap<>();
                    private FakeGateway gateway;
                    private PaymentService service;

                    private static final class FakeGateway implements PaymentGateway {
                        enum Mode { SUCCESS, RETRYABLE, PERMANENT, UNKNOWN }
                        volatile Mode mode = Mode.SUCCESS;
                        final AtomicInteger calls = new AtomicInteger();
                        volatile Optional<PaymentResult> foundByKey = Optional.empty();
                        volatile CountDownLatch entered = new CountDownLatch(0);
                        volatile CountDownLatch release = new CountDownLatch(0);

                        @Override public PaymentResult %4$s(PaymentRequest request, String providerIdempotencyKey) {
                            calls.incrementAndGet();
                            entered.countDown();
                            try {
                                if (!release.await(10, TimeUnit.SECONDS)) {
                                    throw new IllegalStateException("test latch timeout");
                                }
                            } catch (InterruptedException ex) {
                                Thread.currentThread().interrupt();
                                throw new IllegalStateException(ex);
                            }
                            return switch (mode) {
                                case SUCCESS -> new PaymentResult("provider-ref-1", "SUCCEEDED", Instant.now());
                                case RETRYABLE -> throw new PaymentGatewayException(
                                        PaymentGatewayException.Kind.RETRYABLE, "definitive refusal");
                                case PERMANENT -> throw new PaymentGatewayException(
                                        PaymentGatewayException.Kind.PERMANENT, "card refused");
                                case UNKNOWN -> throw new PaymentGatewayException(
                                        PaymentGatewayException.Kind.UNKNOWN, "gateway timeout");
                            };
                        }

                        @Override public Optional<PaymentResult> %5$s(String providerIdempotencyKey) {
                            return foundByKey;
                        }
                    }

                    private IdempotencyRecordRepository fakeRepository() {
                        return (IdempotencyRecordRepository) Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {IdempotencyRecordRepository.class},
                                (proxy, method, args) -> {
                                    synchronized (store) {
                                        return switch (method.getName()) {
                                            case "insertReservation" -> {
                                                String keyHash = (String) args[0];
                                                if (store.containsKey(keyHash)) {
                                                    throw new DataIntegrityViolationException("duplicate key");
                                                }
                                                IdempotencyRecord record = new IdempotencyRecord(
                                                        keyHash, (String) args[1], (String) args[2],
                                                        (Instant) args[3], (Instant) args[4]);
                                                store.put(keyHash, record);
                                                yield 1;
                                            }
                                            case "saveAndFlush" -> {
                                                IdempotencyRecord record = (IdempotencyRecord) args[0];
                                                if (store.containsKey(record.getKeyHash())) {
                                                    throw new DataIntegrityViolationException("duplicate key");
                                                }
                                                store.put(record.getKeyHash(), record);
                                                yield record;
                                            }
                                            case "findById" -> Optional.ofNullable(store.get(args[0]));
                                            case "transition" -> {
                                                IdempotencyRecord record = store.get(args[0]);
                                                if (record != null && record.getStatus() == args[1]) {
                                                    record.setStatus((IdempotencyStatus) args[2]);
                                                    record.setUpdatedAt((Instant) args[3]);
                                                    record.setExpiresAt((Instant) args[4]);
                                                    yield 1;
                                                }
                                                yield 0;
                                            }
                                            case "reclaimExpired" -> {
                                                IdempotencyRecord record = store.get(args[0]);
                                                if (record != null && record.getStatus() == args[1]
                                                        && record.getExpiresAt().isBefore((Instant) args[3])) {
                                                    record.setStatus((IdempotencyStatus) args[2]);
                                                    record.setUpdatedAt((Instant) args[4]);
                                                    record.setExpiresAt((Instant) args[5]);
                                                    yield 1;
                                                }
                                                yield 0;
                                            }
                                            case "complete" -> {
                                                IdempotencyRecord record = store.get(args[0]);
                                                if (record != null && record.getStatus() == args[1]) {
                                                    record.setStatus((IdempotencyStatus) args[2]);
                                                    record.setProviderReference((String) args[3]);
                                                    record.setResponseStatus((String) args[4]);
                                                    record.setUpdatedAt((Instant) args[5]);
                                                    record.setExpiresAt((Instant) args[6]);
                                                    yield 1;
                                                }
                                                yield 0;
                                            }
                                            default -> throw new UnsupportedOperationException(method.getName());
                                        };
                                    }
                                });
                    }

                    private PaymentService newService(FakeGateway fakeGateway) {
                        return new PaymentService(fakeGateway, new IdempotencyService(fakeRepository()));
                    }

                    @BeforeEach void setUp() {
                        store.clear();
                        gateway = new FakeGateway();
                        gateway.release = new CountDownLatch(0);
                        service = newService(gateway);
                    }

                    private PaymentRequest request(String amount) {
                        return new PaymentRequest("order-1", new BigDecimal(amount), "EUR");
                    }

                    @Test void firstPaymentSucceedsAndReplaySkipsGateway() {
                        PaymentResult first = service.%6$s(request("10.00"), SUBJECT, KEY);
                        assertEquals(1, gateway.calls.get());
                        PaymentResult replayed = service.%6$s(request("10.0"), SUBJECT, KEY);
                        assertEquals(first.reference(), replayed.reference());
                        assertEquals(1, gateway.calls.get(), "replay must not charge again");
                        // Simulated restart: fresh services over the same store still replay.
                        PaymentService restarted = newService(gateway);
                        assertEquals(first.reference(), restarted.%6$s(request("10.00"), SUBJECT, KEY).reference());
                        assertEquals(1, gateway.calls.get());
                    }

                    @Test void sameKeyWithDifferentPayloadIsRejected() {
                        service.%6$s(request("10.00"), SUBJECT, KEY);
                        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                                () -> service.%6$s(request("11.00"), SUBJECT, KEY));
                        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
                        assertEquals(1, gateway.calls.get());
                    }

                    @Test void retryableFailureDoesNotBlockLaterRetry() {
                        gateway.mode = FakeGateway.Mode.RETRYABLE;
                        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                                () -> service.%6$s(request("10.00"), SUBJECT, KEY));
                        assertEquals(HttpStatus.BAD_GATEWAY, ex.getStatusCode());
                        gateway.mode = FakeGateway.Mode.SUCCESS;
                        assertNotNull(service.%6$s(request("10.00"), SUBJECT, KEY));
                        assertEquals(2, gateway.calls.get());
                    }

                    @Test void permanentFailureBlocksTheKey() {
                        gateway.mode = FakeGateway.Mode.PERMANENT;
                        ResponseStatusException first = assertThrows(ResponseStatusException.class,
                                () -> service.%6$s(request("10.00"), SUBJECT, KEY));
                        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, first.getStatusCode());
                        ResponseStatusException second = assertThrows(ResponseStatusException.class,
                                () -> service.%6$s(request("10.00"), SUBJECT, KEY));
                        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, second.getStatusCode());
                        assertEquals(1, gateway.calls.get());
                    }

                    @Test void unknownOutcomeIsReconciledInsteadOfRecharged() {
                        gateway.mode = FakeGateway.Mode.UNKNOWN;
                        assertThrows(ResponseStatusException.class,
                                () -> service.%6$s(request("10.00"), SUBJECT, KEY));
                        assertEquals(1, gateway.calls.get());
                        // Retry while the provider lookup finds nothing: still no new charge.
                        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                                () -> service.%6$s(request("10.00"), SUBJECT, KEY));
                        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatusCode());
                        assertEquals(1, gateway.calls.get(), "UNKNOWN must never be blindly re-charged");
                        // Provider confirms acceptance: reconcile, then replay safely.
                        gateway.foundByKey = Optional.of(
                                new PaymentResult("provider-ref-1", "SUCCEEDED", Instant.now()));
                        assertEquals("provider-ref-1", service.%6$s(request("10.00"), SUBJECT, KEY).reference());
                        assertEquals(1, gateway.calls.get());
                    }

                    @Test void expiredReservationCanBeReclaimed() throws Exception {
                        String namespace = "payments:" + SUBJECT;
                        String fingerprint = fingerprint(request("10.00"));
                        String hash = IdempotencyService.%7$s(namespace, KEY);
                        Instant past = Instant.now().minus(1, ChronoUnit.HOURS);
                        store.put(hash, new IdempotencyRecord(hash, namespace, fingerprint, past, past));
                        PaymentResult result = service.%6$s(request("10.00"), SUBJECT, KEY);
                        assertEquals("provider-ref-1", result.reference());
                        assertEquals(1, gateway.calls.get());
                    }

                    @Test void concurrentSameKeyChargesOnce() throws Exception {
                        gateway.entered = new CountDownLatch(1);
                        gateway.release = new CountDownLatch(1);
                        AtomicInteger successes = new AtomicInteger();
                        AtomicInteger conflicts = new AtomicInteger();
                        Runnable attempt = () -> {
                            try {
                                service.%6$s(request("10.00"), SUBJECT, KEY);
                                successes.incrementAndGet();
                            } catch (ResponseStatusException ex) {
                                if (ex.getStatusCode() == HttpStatus.CONFLICT) conflicts.incrementAndGet();
                            }
                        };
                        Thread first = new Thread(attempt);
                        first.start();
                        assertTrue(gateway.entered.await(10, TimeUnit.SECONDS));
                        Thread second = new Thread(attempt);
                        second.start();
                        second.join(TimeUnit.SECONDS.toMillis(10));
                        gateway.release.countDown();
                        first.join(TimeUnit.SECONDS.toMillis(10));
                        assertEquals(1, successes.get());
                        assertEquals(1, conflicts.get());
                        assertEquals(1, gateway.calls.get(), "exactly one charge for concurrent duplicates");
                    }

                    @Test void concurrentDifferentKeysBothSucceed() throws Exception {
                        gateway.entered = new CountDownLatch(2);
                        gateway.release = new CountDownLatch(1);
                        AtomicInteger successes = new AtomicInteger();
                        Runnable first = () -> {
                            service.%6$s(request("10.00"), SUBJECT, KEY);
                            successes.incrementAndGet();
                        };
                        Runnable second = () -> {
                            service.%6$s(request("10.00"), SUBJECT, OTHER_KEY);
                            successes.incrementAndGet();
                        };
                        Thread t1 = new Thread(first);
                        Thread t2 = new Thread(second);
                        t1.start(); t2.start();
                        assertTrue(gateway.entered.await(10, TimeUnit.SECONDS));
                        gateway.release.countDown();
                        t1.join(TimeUnit.SECONDS.toMillis(10));
                        t2.join(TimeUnit.SECONDS.toMillis(10));
                        assertEquals(2, successes.get());
                        assertEquals(2, gateway.calls.get());
                    }

                    private static String fingerprint(PaymentRequest paymentRequest) {
                        String material = paymentRequest.orderReference() + "|"
                                + paymentRequest.amount().stripTrailingZeros().toPlainString() + "|"
                                + paymentRequest.currency() + "|"
                                + (paymentRequest.phoneNumber() == null ? "" : paymentRequest.phoneNumber());
                        try {
                            byte[] digest = MessageDigest.getInstance("SHA-256")
                                    .digest(material.getBytes(StandardCharsets.UTF_8));
                            return java.util.HexFormat.of().formatHex(digest);
                        } catch (Exception impossible) {
                            throw new IllegalStateException(impossible);
                        }
                    }
                }
                """.formatted(testBase, testBase, p, initiate, find, create, hashMethod));
    }

    private static void webhooks(String p, Path root, boolean pt) throws IOException {
        String basePackage = p + ".modules.webhooks";
        Path base = root.resolve("src/main/java").resolve(basePackage.replace('.', '/'));
        String register = pt ? "registarEvento" : "registerEvent";
        String receive = pt ? "receber" : "receive";
        String verify = pt ? "verificar" : "verify";
        write(base.resolve("WebhookSignatureVerifier.java"), """
                package %1$s;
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

                    public boolean %2$s(String timestamp, String payload, String signature) {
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
                """.formatted(basePackage, verify));
        write(base.resolve("PayloadFingerprint.java"), """
                package %1$s;
                import java.math.BigDecimal;
                import java.nio.charset.StandardCharsets;
                import java.security.MessageDigest;
                import java.util.ArrayList;
                import java.util.List;
                import java.util.Map;
                import java.util.TreeMap;

                /**
                 * Stable SHA-256 fingerprint of a verified webhook payload. JSON object
                 * members are sorted, numbers are normalised (1.0 == 1 == 1e0), and
                 * whitespace never changes the fingerprint, so formatting-only retries
                 * replay while changed business data conflicts. Non-JSON payloads fall
                 * back to hashing the raw bytes. No payload content is ever persisted:
                 * only this digest is stored.
                 */
                public final class PayloadFingerprint {
                    private static final int MAX_DEPTH = 64;
                    private static final int MAX_INPUT_CHARS = 1_000_000;

                    private PayloadFingerprint() { }

                    public static String fingerprint(String payload) {
                        String canonical;
                        try {
                            canonical = canonicalise(payload);
                        } catch (RuntimeException invalidJson) {
                            canonical = payload;
                        }
                        try {
                            byte[] digest = MessageDigest.getInstance("SHA-256")
                                    .digest(canonical.getBytes(StandardCharsets.UTF_8));
                            return java.util.HexFormat.of().formatHex(digest);
                        } catch (java.security.NoSuchAlgorithmException impossible) {
                            throw new IllegalStateException("SHA-256 is unavailable", impossible);
                        }
                    }

                    private static String canonicalise(String payload) {
                        if (payload == null || payload.length() > MAX_INPUT_CHARS) {
                            throw new IllegalArgumentException("payload ausente ou excessivo");
                        }
                        Parser parser = new Parser(payload);
                        Object value = parser.parseValue(0);
                        parser.skipWhitespace();
                        if (!parser.atEnd()) throw new IllegalArgumentException("conteúdo extra");
                        StringBuilder out = new StringBuilder();
                        writeValue(value, out);
                        return out.toString();
                    }

                    private static void writeValue(Object value, StringBuilder out) {
                        if (value == null) {
                            out.append("null");
                        } else if (value instanceof Map<?, ?> map) {
                            out.append('{');
                            boolean first = true;
                            for (Map.Entry<?, ?> entry : map.entrySet()) {
                                if (!first) out.append(',');
                                first = false;
                                writeString((String) entry.getKey(), out);
                                out.append(':');
                                writeValue(entry.getValue(), out);
                            }
                            out.append('}');
                        } else if (value instanceof List<?> list) {
                            out.append('[');
                            boolean first = true;
                            for (Object element : list) {
                                if (!first) out.append(',');
                                first = false;
                                writeValue(element, out);
                            }
                            out.append(']');
                        } else if (value instanceof String text) {
                            writeString(text, out);
                        } else if (value instanceof BigDecimal number) {
                            out.append(number.stripTrailingZeros().toPlainString());
                        } else if (value instanceof Boolean bool) {
                            out.append(bool ? "true" : "false");
                        } else {
                            throw new IllegalArgumentException("valor JSON inesperado");
                        }
                    }

                    private static void writeString(String text, StringBuilder out) {
                        out.append('"');
                        for (int i = 0; i < text.length(); i++) {
                            char c = text.charAt(i);
                            switch (c) {
                                case '"' -> out.append("\\\\\\"");
                                case '\\\\' -> out.append("\\\\\\\\");
                                case '\\b' -> out.append("\\\\b");
                                case '\\f' -> out.append("\\\\f");
                                case '\\n' -> out.append("\\\\n");
                                case '\\r' -> out.append("\\\\r");
                                case '\\t' -> out.append("\\\\t");
                                default -> {
                                    if (c < 0x20) out.append(String.format("\\\\u%%04x", (int) c));
                                    else out.append(c);
                                }
                            }
                        }
                        out.append('"');
                    }

                    private static final class Parser {
                        private final String input;
                        private int pos;

                        Parser(String input) { this.input = input; }

                        boolean atEnd() { return pos >= input.length(); }

                        void skipWhitespace() {
                            while (pos < input.length()) {
                                char c = input.charAt(pos);
                                if (c == ' ' || c == '\\t' || c == '\\n' || c == '\\r') pos++;
                                else break;
                            }
                        }

                        Object parseValue(int depth) {
                            if (depth > MAX_DEPTH) throw new IllegalArgumentException("aninhamento excessivo");
                            skipWhitespace();
                            if (atEnd()) throw new IllegalArgumentException("valor ausente");
                            char c = input.charAt(pos);
                            return switch (c) {
                                case '{' -> parseObject(depth);
                                case '[' -> parseArray(depth);
                                case '"' -> parseString();
                                case 't' -> { expect("true"); yield Boolean.TRUE; }
                                case 'f' -> { expect("false"); yield Boolean.FALSE; }
                                case 'n' -> { expect("null"); yield null; }
                                default -> parseNumber();
                            };
                        }

                        private Map<String, Object> parseObject(int depth) {
                            pos++;
                            Map<String, Object> map = new TreeMap<>();
                            skipWhitespace();
                            if (!atEnd() && input.charAt(pos) == '}') { pos++; return map; }
                            while (true) {
                                skipWhitespace();
                                String key = parseString();
                                skipWhitespace();
                                expectChar(':');
                                map.put(key, parseValue(depth + 1));
                                skipWhitespace();
                                if (!atEnd() && input.charAt(pos) == '}') { pos++; return map; }
                                expectChar(',');
                            }
                        }

                        private List<Object> parseArray(int depth) {
                            pos++;
                            List<Object> list = new ArrayList<>();
                            skipWhitespace();
                            if (!atEnd() && input.charAt(pos) == ']') { pos++; return list; }
                            while (true) {
                                list.add(parseValue(depth + 1));
                                skipWhitespace();
                                if (!atEnd() && input.charAt(pos) == ']') { pos++; return list; }
                                expectChar(',');
                            }
                        }

                        private String parseString() {
                            expectChar('"');
                            StringBuilder out = new StringBuilder();
                            while (true) {
                                if (atEnd()) throw new IllegalArgumentException("string por fechar");
                                char c = input.charAt(pos++);
                                if (c == '"') return out.toString();
                                if (c == '\\\\') {
                                    if (atEnd()) throw new IllegalArgumentException("escape incompleto");
                                    char esc = input.charAt(pos++);
                                    switch (esc) {
                                        case '"' -> out.append('"');
                                        case '\\\\' -> out.append('\\\\');
                                        case '/' -> out.append('/');
                                        case 'b' -> out.append('\\b');
                                        case 'f' -> out.append('\\f');
                                        case 'n' -> out.append('\\n');
                                        case 'r' -> out.append('\\r');
                                        case 't' -> out.append('\\t');
                                        case 'u' -> out.append(parseUnicodeEscape());
                                        default -> throw new IllegalArgumentException("escape inválido");
                                    }
                                } else if (c < 0x20) {
                                    throw new IllegalArgumentException("controlo em string");
                                } else {
                                    out.append(c);
                                }
                            }
                        }

                        private char parseUnicodeEscape() {
                            if (pos + 4 > input.length()) throw new IllegalArgumentException("\\\\u incompleto");
                            int value = Integer.parseInt(input.substring(pos, pos + 4), 16);
                            pos += 4;
                            return (char) value;
                        }

                        private BigDecimal parseNumber() {
                            int start = pos;
                            if (!atEnd() && input.charAt(pos) == '-') pos++;
                            while (!atEnd() && Character.isDigit(input.charAt(pos))) pos++;
                            if (!atEnd() && input.charAt(pos) == '.') {
                                pos++;
                                while (!atEnd() && Character.isDigit(input.charAt(pos))) pos++;
                            }
                            if (!atEnd() && (input.charAt(pos) == 'e' || input.charAt(pos) == 'E')) {
                                pos++;
                                if (!atEnd() && (input.charAt(pos) == '+' || input.charAt(pos) == '-')) pos++;
                                while (!atEnd() && Character.isDigit(input.charAt(pos))) pos++;
                            }
                            String token = input.substring(start, pos);
                            try {
                                return new BigDecimal(token);
                            } catch (NumberFormatException invalid) {
                                throw new IllegalArgumentException("número inválido", invalid);
                            }
                        }

                        private void expect(String literal) {
                            if (!input.startsWith(literal, pos)) throw new IllegalArgumentException("literal inválido");
                            pos += literal.length();
                        }

                        private void expectChar(char expected) {
                            skipWhitespace();
                            if (atEnd() || input.charAt(pos) != expected) {
                                throw new IllegalArgumentException("esperado '" + expected + "'");
                            }
                            pos++;
                        }
                    }
                }
                """.formatted(basePackage));
        write(base.resolve("WebhookEvent.java"), """
                package %1$s;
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
        write(base.resolve("WebhookRegistration.java"), """
                package %1$s;

                /** Outcome of presenting an event ID to the store. */
                public enum WebhookRegistration {
                    NEW, DUPLICATE_SAME_PAYLOAD, CONFLICT
                }
                """.formatted(basePackage));
        write(base.resolve("WebhookEventRepository.java"), """
                package %1$s;
                import org.springframework.data.jpa.repository.JpaRepository;
                public interface WebhookEventRepository extends JpaRepository<WebhookEvent, String> { }
                """.formatted(basePackage));
        write(base.resolve("WebhookEventStore.java"), """
                package %1$s;
                import org.springframework.dao.DataIntegrityViolationException;
                import org.springframework.stereotype.Service;
                @Service
                public class WebhookEventStore {
                    private final WebhookEventRepository repository;
                    public WebhookEventStore(WebhookEventRepository repository) { this.repository = repository; }
                    /**
                     * %3$s
                     * Same ID + same fingerprint is a legitimate replay; same ID with a
                     * different fingerprint is a CONFLICT and is never overwritten.
                     * The unique primary-key insert makes the first-write decision atomic.
                     */
                    public WebhookRegistration %2$s(String eventId, String payload) {
                        if (eventId == null || eventId.isBlank() || eventId.length() > 160 || payload == null) {
                            throw new IllegalArgumentException("eventId inválido");
                        }
                        String fingerprint = PayloadFingerprint.fingerprint(payload);
                        try {
                            repository.saveAndFlush(new WebhookEvent(eventId, fingerprint));
                            return WebhookRegistration.NEW;
                        } catch (DataIntegrityViolationException duplicate) {
                            return repository.findById(eventId)
                                    .filter(existing -> fingerprint.equals(existing.getPayloadSha256()))
                                    .map(existing -> WebhookRegistration.DUPLICATE_SAME_PAYLOAD)
                                    .orElse(WebhookRegistration.CONFLICT);
                        }
                    }
                }
                """.formatted(basePackage, register,
                pt ? "Armazena apenas o ID do evento e a impressão digital canónica do payload verificado; nunca persiste payloads nem dados pessoais."
                        : "Stores only the event ID and the canonical fingerprint of the verified payload; never persists provider payloads or personal data."));
        write(base.resolve("WebhookController.java"), """
                package %1$s;
                import org.slf4j.Logger;
                import org.slf4j.LoggerFactory;
                import org.springframework.http.HttpStatus;
                import org.springframework.http.ResponseEntity;
                import java.io.ByteArrayOutputStream;
                import java.io.IOException;
                import java.io.InputStream;
                import java.nio.ByteBuffer;
                import java.nio.charset.CodingErrorAction;
                import java.nio.charset.StandardCharsets;
                import jakarta.servlet.http.HttpServletRequest;
                import org.springframework.web.bind.annotation.PostMapping;
                import org.springframework.web.bind.annotation.RequestHeader;
                import org.springframework.web.bind.annotation.RequestMapping;
                import org.springframework.web.bind.annotation.RestController;

                /** Validates authenticity only. Payment completion still requires provider reconciliation. */
                @RestController
                @RequestMapping("/api/webhooks")
                public class WebhookController {
                    public static final int MAX_BODY_BYTES = 1_000_000;
                    private static final Logger log = LoggerFactory.getLogger(WebhookController.class);
                    private final WebhookSignatureVerifier verifier;
                    private final WebhookEventStore eventStore;
                    public WebhookController(WebhookSignatureVerifier verifier, WebhookEventStore eventStore) {
                        this.verifier = verifier;
                        this.eventStore = eventStore;
                    }

                    @PostMapping("/inbound")
                    public ResponseEntity<Void> %2$s(
                            @RequestHeader("X-Webhook-Timestamp") String timestamp,
                            @RequestHeader("X-Webhook-Signature") String signature,
                            @RequestHeader("X-Webhook-Event-Id") String eventId,
                            HttpServletRequest request) {
                        if (eventId == null || eventId.isBlank() || eventId.length() > 160) {
                            return ResponseEntity.badRequest().build();
                        }
                        if (request.getContentLengthLong() > MAX_BODY_BYTES) {
                            return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).build();
                        }
                        final String payload;
                        try {
                            byte[] body = readBodyLimited(request);
                            payload = StandardCharsets.UTF_8.newDecoder()
                                    .onMalformedInput(CodingErrorAction.REPORT)
                                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                                    .decode(ByteBuffer.wrap(body)).toString();
                        } catch (PayloadTooLargeException excessive) {
                            return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).build();
                        } catch (java.nio.charset.CharacterCodingException invalidUtf8) {
                            return ResponseEntity.badRequest().build();
                        } catch (IOException unreadable) {
                            return ResponseEntity.badRequest().build();
                        }
                        if (!verifier.%3$s(timestamp, payload, signature)) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
                        WebhookRegistration registration = eventStore.%4$s(eventId, payload);
                        return switch (registration) {
                            case NEW, DUPLICATE_SAME_PAYLOAD -> ResponseEntity.accepted().build();
                            case CONFLICT -> {
                                log.warn("webhook event id conflict eventId={}", eventId);
                                yield ResponseEntity.status(HttpStatus.CONFLICT).build();
                            }
                        };
                    }

                    private static byte[] readBodyLimited(HttpServletRequest request)
                            throws IOException, PayloadTooLargeException {
                        try (InputStream input = request.getInputStream();
                             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                            byte[] buffer = new byte[8192];
                            int read;
                            int total = 0;
                            while ((read = input.read(buffer)) != -1) {
                                if (read == 0) continue;
                                total += read;
                                if (total > MAX_BODY_BYTES) throw new PayloadTooLargeException();
                                output.write(buffer, 0, read);
                            }
                            return output.toByteArray();
                        }
                    }

                    private static final class PayloadTooLargeException extends IOException {
                        private static final long serialVersionUID = 1L;
                    }
                }
                """.formatted(basePackage, receive, verify, register));
        webhooksTest(p, root, pt, register, receive, verify);
    }

    private static void webhooksTest(String p, Path root, boolean pt, String register,
                                     String receive, String verify) throws IOException {
        String testBase = p + ".modules.webhooks";
        Path testDir = root.resolve("src/test/java").resolve(testBase.replace('.', '/'));
        write(testDir.resolve("WebhookIdempotencyTest.java"), """
                package %1$s;
                import static org.junit.jupiter.api.Assertions.assertEquals;
                import static org.junit.jupiter.api.Assertions.assertNotEquals;
                import javax.crypto.Mac;
                import javax.crypto.spec.SecretKeySpec;
                import java.lang.reflect.Proxy;
                import java.nio.charset.StandardCharsets;
                import java.time.Instant;
                import java.util.ArrayList;
                import java.util.List;
                import java.util.Map;
                import java.util.Optional;
                import java.util.concurrent.ConcurrentHashMap;
                import java.util.concurrent.atomic.AtomicInteger;
                import org.junit.jupiter.api.BeforeEach;
                import org.junit.jupiter.api.Test;
                import org.springframework.dao.DataIntegrityViolationException;
                import org.springframework.http.HttpStatus;
                import org.springframework.mock.web.MockHttpServletRequest;

                /** Collision and replay tests with a fake store; no provider is contacted. */
                class WebhookIdempotencyTest {
                    private static final String SECRET = "test-only-webhook-secret";
                    private static final String EVENT = "evt_1234567890";

                    private final Map<String, WebhookEvent> store = new ConcurrentHashMap<>();
                    private WebhookEventStore eventStore;
                    private WebhookController controller;

                    private WebhookEventRepository fakeRepository() {
                        return (WebhookEventRepository) Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {WebhookEventRepository.class},
                                (proxy, method, args) -> {
                                    synchronized (store) {
                                        return switch (method.getName()) {
                                            case "saveAndFlush" -> {
                                                WebhookEvent event = (WebhookEvent) args[0];
                                                if (store.containsKey(event.getEventId())) {
                                                    throw new DataIntegrityViolationException("duplicate event");
                                                }
                                                store.put(event.getEventId(), event);
                                                yield event;
                                            }
                                            case "findById" -> Optional.ofNullable(store.get(args[0]));
                                            default -> throw new UnsupportedOperationException(method.getName());
                                        };
                                    }
                                });
                    }

                    @BeforeEach void setUp() {
                        store.clear();
                        eventStore = new WebhookEventStore(fakeRepository());
                        controller = new WebhookController(new WebhookSignatureVerifier(SECRET), eventStore);
                    }

                    private String signature(String timestamp, String payload) throws Exception {
                        Mac mac = Mac.getInstance("HmacSHA256");
                        mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
                        byte[] signed = mac.doFinal((timestamp + "." + payload).getBytes(StandardCharsets.UTF_8));
                        return "sha256=" + java.util.HexFormat.of().formatHex(signed);
                    }

                    private MockHttpServletRequest request(String payload) {
                        MockHttpServletRequest request = new MockHttpServletRequest();
                        request.setContent(payload.getBytes(StandardCharsets.UTF_8));
                        return request;
                    }

                    @Test void firstEventIsNewAndExactDuplicateReplays() {
                        String payload = "{\\"type\\":\\"payment.completed\\",\\"amount\\":10}";
                        assertEquals(WebhookRegistration.NEW, eventStore.%2$s(EVENT, payload));
                        assertEquals(WebhookRegistration.DUPLICATE_SAME_PAYLOAD, eventStore.%2$s(EVENT, payload));
                        assertEquals(1, store.size());
                    }

                    @Test void reformattedPayloadWithSameBusinessDataReplays() {
                        String payload = "{\\"type\\":\\"payment.completed\\",\\"amount\\":10,\\"currency\\":\\"EUR\\"}";
                        String reformatted = "{ \\"currency\\" : \\"EUR\\" , \\"amount\\" : 10.0 , \\"type\\" : \\"payment.completed\\" }";
                        assertEquals(WebhookRegistration.NEW, eventStore.%2$s(EVENT, payload));
                        assertEquals(WebhookRegistration.DUPLICATE_SAME_PAYLOAD, eventStore.%2$s(EVENT, reformatted));
                    }

                    @Test void sameIdWithChangedBusinessDataConflicts() {
                        String payload = "{\\"type\\":\\"payment.completed\\",\\"amount\\":10}";
                        String changed = "{\\"type\\":\\"payment.completed\\",\\"amount\\":999}";
                        assertEquals(WebhookRegistration.NEW, eventStore.%2$s(EVENT, payload));
                        assertEquals(WebhookRegistration.CONFLICT, eventStore.%2$s(EVENT, changed));
                        assertEquals(1, store.size(), "conflicting payload must never replace the stored event");
                    }

                    @Test void fingerprintIgnoresFormattingButNotBusinessChanges() {
                        assertEquals(PayloadFingerprint.fingerprint("{\\"b\\":1,\\"a\\":2}"),
                                PayloadFingerprint.fingerprint("{ \\"a\\" : 2.0 , \\"b\\" : 1e0 }"));
                        assertNotEquals(PayloadFingerprint.fingerprint("{\\"a\\":1}"),
                                PayloadFingerprint.fingerprint("{\\"a\\":2}"));
                    }

                    @Test void controllerAcceptsReplayRejectsConflictAndBadSignature() throws Exception {
                        String timestamp = Long.toString(Instant.now().getEpochSecond());
                        String payload = "{\\"type\\":\\"payment.completed\\",\\"amount\\":10}";
                        String changed = "{\\"type\\":\\"payment.completed\\",\\"amount\\":11}";
                        assertEquals(HttpStatus.ACCEPTED, controller.%3$s(timestamp,
                                signature(timestamp, payload), EVENT, request(payload)).getStatusCode());
                        assertEquals(HttpStatus.ACCEPTED, controller.%3$s(timestamp,
                                signature(timestamp, payload), EVENT, request(payload)).getStatusCode());
                        assertEquals(HttpStatus.CONFLICT, controller.%3$s(timestamp,
                                signature(timestamp, changed), EVENT, request(changed)).getStatusCode());
                        assertEquals(HttpStatus.UNAUTHORIZED, controller.%3$s(timestamp,
                                "sha256=00", "evt_other", request(payload)).getStatusCode());
                        assertEquals(1, store.size());
                    }

                    @Test void oversizedBodyIsRejectedBeforeHmacOrPersistence() throws Exception {
                        String timestamp = Long.toString(Instant.now().getEpochSecond());
                        MockHttpServletRequest oversized = new MockHttpServletRequest();
                        oversized.setContent(new byte[WebhookController.MAX_BODY_BYTES + 1]);
                        assertEquals(HttpStatus.PAYLOAD_TOO_LARGE,
                                controller.%3$s(timestamp, "sha256=00", EVENT, oversized).getStatusCode());
                        assertEquals(0, store.size(), "oversized requests must not reach signature verification or storage");
                    }

                    @Test void chunkedOversizedBodyIsRejectedWhileStreaming() throws Exception {
                        String timestamp = Long.toString(Instant.now().getEpochSecond());
                        MockHttpServletRequest oversized = new MockHttpServletRequest() {
                            @Override public long getContentLengthLong() { return -1L; }
                        };
                        oversized.setContent(new byte[WebhookController.MAX_BODY_BYTES + 1]);
                        assertEquals(HttpStatus.PAYLOAD_TOO_LARGE,
                                controller.%3$s(timestamp, "sha256=00", EVENT, oversized).getStatusCode());
                        assertEquals(0, store.size(), "streamed oversized requests must not reach signature verification or storage");
                    }

                    @Test void concurrentDuplicateDeliveryRegistersOnce() throws Exception {
                        String payload = "{\\"type\\":\\"payment.completed\\",\\"amount\\":10}";
                        int threads = 8;
                        AtomicInteger fresh = new AtomicInteger();
                        AtomicInteger replays = new AtomicInteger();
                        Thread[] workers = new Thread[threads];
                        for (int i = 0; i < threads; i++) {
                            workers[i] = new Thread(() -> {
                                WebhookRegistration outcome = eventStore.%2$s(EVENT, payload);
                                if (outcome == WebhookRegistration.NEW) fresh.incrementAndGet();
                                else if (outcome == WebhookRegistration.DUPLICATE_SAME_PAYLOAD) replays.incrementAndGet();
                            });
                        }
                        for (Thread worker : workers) worker.start();
                        for (Thread worker : workers) worker.join();
                        assertEquals(1, fresh.get());
                        assertEquals(threads - 1, replays.get());
                        assertEquals(1, store.size());
                    }
                }
                """.formatted(testBase, register, receive));

        write(testDir.resolve("WebhookFuzzTest.java"), """
                package %1$s;

                import static org.junit.jupiter.api.Assertions.assertEquals;
                import static org.junit.jupiter.api.Assertions.assertTrue;
                import java.util.Random;
                import org.junit.jupiter.api.Test;

                /** Deterministic parser fuzz smoke test; keep the seed fixed for reproducibility. */
                class WebhookFuzzTest {
                    @Test void arbitraryInputsProduceStableBoundedFingerprints() {
                        Random random = new Random(0x4A494E49544CL);
                        String alphabet = "{}[]\\\"\\\\,:0123456789abcdef ABCDEF\\n\\r\\t<>/";
                        for (int sample = 0; sample < 2500; sample++) {
                            int length = random.nextInt(512);
                            StringBuilder input = new StringBuilder(length);
                            for (int i = 0; i < length; i++) {
                                input.append(alphabet.charAt(random.nextInt(alphabet.length())));
                            }
                            String value = input.toString();
                            String first = PayloadFingerprint.fingerprint(value);
                            assertTrue(first.matches("[0-9a-f]{64}"), "fingerprint must remain a SHA-256 hex digest");
                            assertEquals(first, PayloadFingerprint.fingerprint(value),
                                    "same bytes must always produce the same fingerprint");
                        }
                    }

                    @Test void canonicalJsonFormattingDoesNotChangeDigest() {
                        assertEquals(PayloadFingerprint.fingerprint("{\\"b\\":1,\\"a\\":2}"),
                                PayloadFingerprint.fingerprint("{ \\"a\\" : 2.0 , \\"b\\" : 1e0 }"));
                    }
                }
                """.formatted(testBase));
    }

    private static void idempotency(String p, Path root, boolean pt) throws IOException {
        String basePackage = p + ".modules.idempotency";
        Path base = root.resolve("src/main/java").resolve(basePackage.replace('.', '/'));
        String claim = pt ? "reivindicar" : "claim";
        String markSucceeded = pt ? "marcarSucesso" : "markSucceeded";
        String markFailed = pt ? "marcarFalha" : "markFailed";
        String stableKey = pt ? "chaveEstavel" : "stableProviderKey";
        String hashMethod = pt ? "hashDaChave" : "keyHash";
        write(base.resolve("IdempotencyStatus.java"), """
                package %1$s;

                /** Lifecycle of one idempotency reservation. UNKNOWN means the outcome
                 *  must be reconciled with the provider before any new attempt. */
                public enum IdempotencyStatus {
                    IN_PROGRESS, SUCCEEDED, RETRYABLE_FAILURE, PERMANENT_FAILURE, UNKNOWN
                }
                """.formatted(basePackage));
        write(base.resolve("IdempotencyRecord.java"), """
                package %1$s;
                import jakarta.persistence.Column;
                import jakarta.persistence.Entity;
                import jakarta.persistence.EnumType;
                import jakarta.persistence.Enumerated;
                import jakarta.persistence.Id;
                import jakarta.persistence.Table;
                import java.time.Instant;
                @Entity
                @Table(name = "jinit_idempotency_keys")
                public class IdempotencyRecord {
                    @Id @Column(name = "idempotency_key_hash", nullable = false, length = 64)
                    private String keyHash;
                    @Column(name = "namespace", nullable = false, length = 160)
                    private String namespace;
                    @Column(name = "request_fingerprint", nullable = false, length = 64)
                    private String requestFingerprint;
                    @Enumerated(EnumType.STRING)
                    @Column(name = "status", nullable = false, length = 32)
                    private IdempotencyStatus status = IdempotencyStatus.IN_PROGRESS;
                    @Column(name = "provider_reference", length = 255)
                    private String providerReference;
                    @Column(name = "provider_transaction_id", length = 15, unique = true)
                    private String providerTransactionId;
                    @Column(name = "response_status", length = 64)
                    private String responseStatus;
                    @Column(name = "created_at", nullable = false)
                    private Instant createdAt = Instant.now();
                    @Column(name = "updated_at", nullable = false)
                    private Instant updatedAt = Instant.now();
                    @Column(name = "expires_at", nullable = false)
                    private Instant expiresAt;
                    protected IdempotencyRecord() { }
                    public IdempotencyRecord(String keyHash, String namespace, String requestFingerprint,
                                             Instant createdAt, Instant expiresAt) {
                        this.keyHash = keyHash;
                        this.namespace = namespace;
                        this.requestFingerprint = requestFingerprint;
                        this.createdAt = createdAt;
                        this.updatedAt = createdAt;
                        this.expiresAt = expiresAt;
                    }
                    public String getKeyHash() { return keyHash; }
                    public String getNamespace() { return namespace; }
                    public String getRequestFingerprint() { return requestFingerprint; }
                    public IdempotencyStatus getStatus() { return status; }
                    public String getProviderReference() { return providerReference; }
                    public String getProviderTransactionId() { return providerTransactionId; }
                    public String getResponseStatus() { return responseStatus; }
                    public Instant getCreatedAt() { return createdAt; }
                    public Instant getUpdatedAt() { return updatedAt; }
                    public Instant getExpiresAt() { return expiresAt; }
                    public void setStatus(IdempotencyStatus status) { this.status = status; }
                    public void setProviderReference(String providerReference) { this.providerReference = providerReference; }
                    public void setProviderTransactionId(String providerTransactionId) { this.providerTransactionId = providerTransactionId; }
                    public void setResponseStatus(String responseStatus) { this.responseStatus = responseStatus; }
                    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
                    public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }
                }
                """.formatted(basePackage));
        write(base.resolve("IdempotencyRecordRepository.java"), """
                package %1$s;
                import java.time.Instant;
                import java.util.Optional;
                import jakarta.persistence.LockModeType;
                import org.springframework.data.jpa.repository.JpaRepository;
                import org.springframework.data.jpa.repository.Lock;
                import org.springframework.data.jpa.repository.Modifying;
                import org.springframework.data.jpa.repository.Query;
                import org.springframework.transaction.annotation.Propagation;
                import org.springframework.transaction.annotation.Transactional;
                /** Spring Data repository contracts remain in English. Conditional updates
                 *  make every lifecycle transition atomic at the database. */
                public interface IdempotencyRecordRepository extends JpaRepository<IdempotencyRecord, String> {
                    /**
                     * Uses INSERT rather than JpaRepository.save(): the entity has an assigned ID,
                     * so save() may choose merge and overwrite an existing reservation.
                     */
                    @Modifying
                    @Transactional(propagation = Propagation.REQUIRES_NEW)
                    @Query(value = "INSERT INTO jinit_idempotency_keys "
                            + "(idempotency_key_hash, namespace, request_fingerprint, status, created_at, updated_at, expires_at) "
                            + "VALUES (:keyHash, :namespace, :requestFingerprint, 'IN_PROGRESS', :createdAt, :createdAt, :expiresAt)",
                            nativeQuery = true)
                    int insertReservation(String keyHash, String namespace, String requestFingerprint,
                                          Instant createdAt, Instant expiresAt);

                    @Lock(LockModeType.PESSIMISTIC_WRITE)
                    @Query("SELECT r FROM IdempotencyRecord r WHERE r.keyHash = :keyHash")
                    Optional<IdempotencyRecord> findLockedByKeyHash(String keyHash);

                    @Lock(LockModeType.PESSIMISTIC_WRITE)
                    @Query("SELECT r FROM IdempotencyRecord r WHERE r.providerTransactionId = :transactionId")
                    Optional<IdempotencyRecord> findLockedByProviderTransactionId(String transactionId);

                    @Modifying(clearAutomatically = true, flushAutomatically = true)
                    @Query("UPDATE IdempotencyRecord r SET r.status = :to, r.providerReference = :providerReference, "
                            + "r.responseStatus = :responseStatus, r.updatedAt = :now, r.expiresAt = :expires "
                            + "WHERE r.providerTransactionId = :transactionId "
                            + "AND r.status <> :excludeOne AND r.status <> :excludeTwo")
                    int reconcile(String transactionId, IdempotencyStatus to, String providerReference,
                                  String responseStatus, Instant now, Instant expires,
                                  IdempotencyStatus excludeOne, IdempotencyStatus excludeTwo);

                    @Modifying(clearAutomatically = true, flushAutomatically = true)
                    @Query("UPDATE IdempotencyRecord r SET r.status = :to, r.updatedAt = :now, r.expiresAt = :expires "
                            + "WHERE r.keyHash = :keyHash AND r.status = :from")
                    int transition(String keyHash, IdempotencyStatus from, IdempotencyStatus to, Instant now, Instant expires);

                    @Modifying(clearAutomatically = true, flushAutomatically = true)
                    @Query("UPDATE IdempotencyRecord r SET r.status = :to, r.providerReference = :providerReference, "
                            + "r.responseStatus = :responseStatus, r.updatedAt = :now, r.expiresAt = :expires "
                            + "WHERE r.keyHash = :keyHash AND r.status = :from")
                    int complete(String keyHash, IdempotencyStatus from, IdempotencyStatus to,
                                 String providerReference, String responseStatus, Instant now, Instant expires);

                    @Modifying(clearAutomatically = true, flushAutomatically = true)
                    @Query("UPDATE IdempotencyRecord r SET r.status = :to, r.updatedAt = :now, r.expiresAt = :expires "
                            + "WHERE r.keyHash = :keyHash AND r.status = :from AND r.expiresAt < :expiredBefore")
                    int reclaimExpired(String keyHash, IdempotencyStatus from, IdempotencyStatus to,
                                       Instant expiredBefore, Instant now, Instant expires);
                }
                """.formatted(basePackage));
        write(base.resolve("IdempotencyService.java"), """
                package %1$s;
                import java.nio.charset.StandardCharsets;
                import java.security.MessageDigest;
                import java.security.NoSuchAlgorithmException;
                import java.time.Duration;
                import java.time.Instant;
                import org.springframework.dao.DataIntegrityViolationException;
                import org.springframework.http.HttpStatus;
                import org.springframework.stereotype.Service;
                import org.springframework.transaction.annotation.Transactional;
                import org.springframework.web.server.ResponseStatusException;
                @Service
                public class IdempotencyService {
                    /** Reservation lease. Must exceed the worst-case downstream latency;
                     *  the stable provider key still deduplicates a late completion. */
                    private static final Duration LEASE = Duration.ofMinutes(30);

                    public enum Outcome {
                        CLAIMED, REPLAY_SUCCEEDED, FINGERPRINT_CONFLICT, IN_PROGRESS, PERMANENT_FAILURE, UNKNOWN_OUTCOME
                    }

                    public record Claim(Outcome outcome, String providerReference, String responseStatus, Instant createdAt) { }

                    private final IdempotencyRecordRepository repository;
                    public IdempotencyService(IdempotencyRecordRepository repository) { this.repository = repository; }

                    /** %11$s */
                    public static String %2$s(String namespace, String key) {
                        try {
                            byte[] digest = MessageDigest.getInstance("SHA-256")
                                    .digest((namespace + ":" + key).getBytes(StandardCharsets.UTF_8));
                            return java.util.HexFormat.of().formatHex(digest);
                        } catch (NoSuchAlgorithmException impossible) {
                            throw new IllegalStateException("SHA-256 is unavailable", impossible);
                        }
                    }

                    /** Stable provider-side key derived from the claim; safe to reuse across retries. */
                    public String %3$s(String namespace, String key) {
                        validate(namespace, key);
                        return "jinit:" + %2$s(namespace, key);
                    }

                    /**
                     * Atomically claims {@code key} for {@code namespace} bound to the
                     * request fingerprint. The unique primary-key insert is the claim;
                     * %12$s Transitions after a duplicate use conditional updates, so
                     * concurrent workers cannot both win. Expired IN_PROGRESS leases
                     * can be reclaimed; SUCCEEDED claims replay their stored response.
                     */
                    public Claim %4$s(String namespace, String key, String requestFingerprint) {
                        validate(namespace, key);
                        if (requestFingerprint == null || !requestFingerprint.matches("[0-9a-f]{64}")) {
                            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "%8$s");
                        }
                        String keyHash = %2$s(namespace, key);
                        Instant now = Instant.now();
                        Instant expires = now.plus(LEASE);
                        try {
                            repository.insertReservation(keyHash, namespace, requestFingerprint, now, expires);
                            return new Claim(Outcome.CLAIMED, null, null, now);
                        } catch (DataIntegrityViolationException duplicate) {
                            // Fall through and decide from the stored record.
                        }
                        IdempotencyRecord existing = repository.findById(keyHash)
                                .orElseThrow(() -> new IllegalStateException("Idempotency reservation disappeared"));
                        if (!requestFingerprint.equals(existing.getRequestFingerprint())) {
                            return new Claim(Outcome.FINGERPRINT_CONFLICT, null, null, existing.getCreatedAt());
                        }
                        return switch (existing.getStatus()) {
                            case SUCCEEDED -> new Claim(Outcome.REPLAY_SUCCEEDED,
                                    existing.getProviderReference(), existing.getResponseStatus(), existing.getCreatedAt());
                            case PERMANENT_FAILURE -> new Claim(Outcome.PERMANENT_FAILURE,
                                    existing.getProviderReference(), existing.getResponseStatus(), existing.getCreatedAt());
                            case UNKNOWN -> new Claim(Outcome.UNKNOWN_OUTCOME,
                                    existing.getProviderReference(), existing.getResponseStatus(), existing.getCreatedAt());
                            case RETRYABLE_FAILURE -> repository.transition(keyHash,
                                    IdempotencyStatus.RETRYABLE_FAILURE, IdempotencyStatus.IN_PROGRESS, now, expires) == 1
                                    ? new Claim(Outcome.CLAIMED, null, null, now)
                                    : new Claim(Outcome.IN_PROGRESS, null, null, existing.getCreatedAt());
                            case IN_PROGRESS -> existing.getExpiresAt().isBefore(now)
                                    && repository.reclaimExpired(keyHash,
                                            IdempotencyStatus.IN_PROGRESS, IdempotencyStatus.IN_PROGRESS, now, now, expires) == 1
                                    ? new Claim(Outcome.CLAIMED, null, null, now)
                                    : new Claim(Outcome.IN_PROGRESS, null, null, existing.getCreatedAt());
                        };
                    }

                    public boolean %5$s(String namespace, String key, String providerReference, String responseStatus) {
                        validate(namespace, key);
                        String keyHash = %2$s(namespace, key);
                        Instant now = Instant.now();
                        Instant expires = now.plus(LEASE);
                        int updated = repository.complete(keyHash, IdempotencyStatus.IN_PROGRESS,
                                IdempotencyStatus.SUCCEEDED, providerReference, responseStatus, now, expires);
                        if (updated == 0) {
                            updated = repository.complete(keyHash, IdempotencyStatus.UNKNOWN,
                                    IdempotencyStatus.SUCCEEDED, providerReference, responseStatus, now, expires);
                        }
                        return updated == 1;
                    }

                    public boolean %6$s(String namespace, String key, IdempotencyStatus target) {
                        validate(namespace, key);
                        if (target != IdempotencyStatus.RETRYABLE_FAILURE
                                && target != IdempotencyStatus.PERMANENT_FAILURE
                                && target != IdempotencyStatus.UNKNOWN) {
                            throw new IllegalArgumentException("Unsupported failure status: " + target);
                        }
                        String keyHash = %2$s(namespace, key);
                        Instant now = Instant.now();
                        return repository.transition(keyHash, IdempotencyStatus.IN_PROGRESS, target,
                                now, now.plus(LEASE)) == 1;
                    }

                    /** Persist the provider correlation ID before the network call can emit a webhook. */
                    @Transactional
                    public boolean bindProviderTransactionId(String namespace, String key, String transactionId) {
                        validate(namespace, key);
                        if (transactionId == null || !transactionId.matches("[A-Fa-f0-9]{15}")) {
                            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid provider transaction ID");
                        }
                        String keyHash = %2$s(namespace, key);
                        IdempotencyRecord record = repository.findLockedByKeyHash(keyHash).orElse(null);
                        if (record == null || record.getStatus() != IdempotencyStatus.IN_PROGRESS) return false;
                        if (record.getProviderTransactionId() != null) {
                            return record.getProviderTransactionId().equalsIgnoreCase(transactionId);
                        }
                        record.setProviderTransactionId(transactionId.toUpperCase(java.util.Locale.ROOT));
                        record.setUpdatedAt(Instant.now());
                        repository.saveAndFlush(record);
                        return true;
                    }

                    /**
                     * Reconcile a webhook only after a fresh provider-side lookup has
                     * verified its transaction ID, amount, currency and provider state.
                     * PENDING remains UNKNOWN (never retry blindly); PAID and FAILED
                     * become terminal states. Stale events cannot downgrade a terminal result.
                     */
                    @Transactional
                    public boolean reconcileProviderResult(String transactionId, String providerReference, String providerStatus) {
                        if (transactionId == null || !transactionId.matches("[A-Fa-f0-9]{15}")
                                || providerReference == null || providerReference.isBlank()
                                || !java.util.Set.of("PENDING", "PAID", "FAILED").contains(providerStatus)) {
                            return false;
                        }
                        Instant now = Instant.now();
                        Instant expires = now.plus(LEASE);
                        IdempotencyStatus target;
                        IdempotencyStatus excludeOne;
                        IdempotencyStatus excludeTwo;
                        String responseStatus = providerStatus;
                        switch (providerStatus) {
                            case "PAID" -> {
                                target = IdempotencyStatus.SUCCEEDED;
                                // A previously terminal provider failure must not be silently rewritten.
                                excludeOne = IdempotencyStatus.PERMANENT_FAILURE;
                                excludeTwo = IdempotencyStatus.PERMANENT_FAILURE;
                            }
                            case "FAILED" -> {
                                target = IdempotencyStatus.PERMANENT_FAILURE;
                                // A confirmed success is terminal and cannot be downgraded by a stale event.
                                excludeOne = IdempotencyStatus.SUCCEEDED;
                                excludeTwo = IdempotencyStatus.SUCCEEDED;
                            }
                            default -> {
                                target = IdempotencyStatus.UNKNOWN;
                                // Pending is never allowed to replace either terminal outcome.
                                excludeOne = IdempotencyStatus.SUCCEEDED;
                                excludeTwo = IdempotencyStatus.PERMANENT_FAILURE;
                            }
                        }
                        int updated = repository.reconcile(transactionId.toUpperCase(java.util.Locale.ROOT),
                                target, providerReference, responseStatus, now, expires, excludeOne, excludeTwo);
                        if (updated == 1) return true;

                        IdempotencyRecord current = repository.findLockedByProviderTransactionId(
                                transactionId.toUpperCase(java.util.Locale.ROOT)).orElse(null);
                        if (current == null) return false;
                        return switch (providerStatus) {
                            case "PAID" -> current.getStatus() == IdempotencyStatus.SUCCEEDED
                                    && "PAID".equals(current.getResponseStatus());
                            case "FAILED" -> current.getStatus() == IdempotencyStatus.PERMANENT_FAILURE
                                    && "FAILED".equals(current.getResponseStatus());
                            default -> current.getStatus() == IdempotencyStatus.UNKNOWN
                                    && "PENDING".equals(current.getResponseStatus());
                        };
                    }

                    private static void validate(String namespace, String key) {
                        if (namespace == null || namespace.isBlank() || namespace.length() > 160
                                || namespace.chars().anyMatch(Character::isISOControl)) {
                            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "%9$s");
                        }
                        if (key == null || !key.matches("[A-Za-z0-9._~-]{16,128}")) {
                            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "%10$s");
                        }
                    }
                }
                """.formatted(basePackage, hashMethod, stableKey, claim, markSucceeded, markFailed, stableKey,
                pt ? "Impressão digital do pedido inválida" : "Invalid request fingerprint",
                pt ? "Namespace de idempotência inválido" : "Invalid idempotency namespace",
                pt ? "Idempotency-Key deve conter entre 16 e 128 caracteres seguros" : "Idempotency-Key must contain 16 to 128 safe characters",
                pt ? "Só é armazenado um hash SHA-256 com namespace; a chave do cliente nunca é persistida."
                        : "Only a namespaced SHA-256 digest is stored; the client key is never persisted.",
                pt ? "Não coloques uma transacção externa neste método: uma inserção duplicada tem de ser revertida independentemente antes de ser indicada como chave existente."
                        : "Do not put an outer transaction around this method: a duplicate insert must roll back independently before it is reported as an existing key."));

        String testPackage = p + ".modules.idempotency";
        write(root.resolve("src/test/java").resolve(testPackage.replace('.', '/'))
                .resolve("IdempotencyReconciliationTest.java"), """
                package %1$s;

                import static org.junit.jupiter.api.Assertions.assertEquals;
                import static org.junit.jupiter.api.Assertions.assertFalse;
                import static org.junit.jupiter.api.Assertions.assertTrue;
                import org.junit.jupiter.api.Test;
                import org.springframework.beans.factory.annotation.Autowired;
                import org.springframework.boot.test.context.SpringBootTest;
                import org.springframework.test.context.ActiveProfiles;

                @SpringBootTest
                @ActiveProfiles("test")
                class IdempotencyReconciliationTest {
                    @Autowired IdempotencyService service;

                    @Test void pendingPaymentReconcilesOnceAndCannotBeDowngraded() {
                        String key = "reconciliation-test-001";
                        String transactionId = "ABCDEF012345678";
                        String fingerprint = "a".repeat(64);
                        assertEquals(IdempotencyService.Outcome.CLAIMED,
                                service.%2$s("payments", key, fingerprint).outcome());
                        assertTrue(service.bindProviderTransactionId("payments", key, transactionId));
                        assertTrue(service.reconcileProviderResult(transactionId, "50625c7f-894b-410b-9ee8-6ef958a534d9", "PENDING"));
                        assertEquals(IdempotencyService.Outcome.UNKNOWN_OUTCOME,
                                service.%2$s("payments", key, fingerprint).outcome());
                        assertTrue(service.reconcileProviderResult(transactionId, "50625c7f-894b-410b-9ee8-6ef958a534d9", "PAID"));
                        IdempotencyService.Claim paid = service.%2$s("payments", key, fingerprint);
                        assertEquals(IdempotencyService.Outcome.REPLAY_SUCCEEDED, paid.outcome());
                        assertEquals("PAID", paid.responseStatus());
                        assertFalse(service.reconcileProviderResult(transactionId, "50625c7f-894b-410b-9ee8-6ef958a534d9", "FAILED"));
                        assertEquals("PAID", service.%2$s("payments", key, fingerprint).responseStatus());
                    }

                    @Test void unknownProviderTransactionCannotReconcileAnUnmappedPayment() {
                        // Distinct from the mapping created by the other test in this
                        // shared Spring test context; no local claim owns this provider ID.
                        assertFalse(service.reconcileProviderResult("FEDCBA987654321",
                                "50625c7f-894b-410b-9ee8-6ef958a534d9", "PAID"));
                    }
                }
                """.formatted(testPackage, claim));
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
            case "payments" -> pt ? "O endpoint exige autenticação e Idempotency-Key; a reserva é criada por INSERT atómico com chave única e inclui fingerprint, expiração, chave estável e replay. UNKNOWN nunca é recarregado às cegas. Existe um adapter opcional AppyPay GPO para AOA/Multicaixa Express, activado apenas com JINIT_PAYMENTS_PROVIDER=appypay; usa OAuth2, merchantTransactionId determinístico, lookup do charge e reconciliação de webhooks com comparação de montante/moeda/transacção. O fornecedor vem desactivado por defeito; configura credenciais e um método GPO aprovado por secret manager/env e valida sandbox antes de live. Não uses as credenciais no repositório." : "The endpoint requires authentication and Idempotency-Key; reservations use an atomic unique-key INSERT and include request fingerprint, expiry, stable provider key and replay. UNKNOWN is never blindly re-charged. An optional AppyPay GPO adapter for AOA/Multicaixa Express is available and enabled only with JINIT_PAYMENTS_PROVIDER=appypay; it uses OAuth2, a deterministic merchantTransactionId, charge lookup and webhook reconciliation that compares amount/currency/transaction. The provider is disabled by default; configure credentials and an approved GPO method through a secret manager/environment and validate sandbox before live. Never commit credentials.";
            case "webhooks" -> pt ? "O endpoint genérico valida HMAC-SHA256, janela temporal e corpos até 1 000 000 bytes; guarda ID e fingerprint canónico, rejeita reuse com conteúdo diferente e aceita replay idêntico. Quando o módulo payments está seleccionado, existe também /api/webhooks/appypay: o callback é apenas um aviso; o servidor consulta o charge na API AppyPay e compara referência, merchantTransactionId, montante e AOA antes de reconciliar. AppyPay não deve ser tratado como se assinasse um header HMAC genérico. Testa os callbacks de sandbox e configura protecção de rede/rate limit antes de produção." : "The generic endpoint validates HMAC-SHA256, timestamp tolerance and bodies up to 1,000,000 bytes; it stores event ID plus canonical fingerprint, rejects same-ID/different-content reuse and accepts identical replays. When the payments module is selected, /api/webhooks/appypay is also generated: the callback is only a notification; the server fetches the charge from AppyPay and compares reference, merchantTransactionId, amount and AOA before reconciling. Do not assume AppyPay signs the generic HMAC header. Test sandbox callbacks and configure network protection/rate limits before production.";
            case "secure-uploads" -> pt ? "O limite de tamanho é apenas um controlo inicial. Acrescenta detecção MIME pelo conteúdo, armazenamento fora do webroot, nomes aleatórios e antivírus." : "The size limit is an initial control only. Add content-based MIME detection, storage outside the webroot, random names and antivirus.";
            case "ssrf-protection" -> pt ? "A allowlist não bloqueia DNS rebinding, IPs privados ou redirects. Resolve e valida todos os IPs, fixa o destino e revalida cada redirect." : "The allowlist does not stop DNS rebinding, private IPs or redirects. Resolve and validate all IPs, pin the destination and revalidate each redirect.";
            case "mfa-totp" -> pt ? "O contrato não implementa TOTP. Acrescenta provisionamento seguro, janela anti-replay, recovery codes e enforcement em operações sensíveis." : "The contract does not implement TOTP. Add secure provisioning, replay protection, recovery codes and enforcement for sensitive actions.";
            case "field-encryption" -> pt ? "Não guardes a chave no código ou em application.yml. Usa envelope encryption, KMS/Vault, rotação e versionamento." : "Do not store keys in code or application.yml. Use envelope encryption, KMS/Vault, rotation and key versioning.";
            case "password-breach-check" -> pt ? "Liga um fornecedor com modelo de privacidade adequado; nunca transmitas a password em texto claro sem um protocolo seguro." : "Connect a provider with an appropriate privacy model; never transmit plaintext passwords without a privacy-preserving protocol.";
            case "idempotency" -> pt ? "A reserva usa uma inserção atómica protegida por chave primária única e só guarda um hash SHA-256 namespaced da chave, com estado, fingerprint do pedido, timestamps e expiração. Transições usam updates condicionais atómicos e respostas SUCCEEDED são repetidas sem nova operação. Define a retenção adequada ao fornecedor antes de produção." : "Reservation uses an atomic insert protected by a unique primary key and stores only a namespaced SHA-256 key digest, with status, request fingerprint, timestamps and expiry. Transitions use atomic conditional updates, and SUCCEEDED responses replay without a new operation. Set provider-appropriate retention before production.";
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
