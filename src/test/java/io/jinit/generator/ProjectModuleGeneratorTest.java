package io.jinit.generator;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import io.jinit.domain.ProjectConfig;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProjectModuleGeneratorTest {
    @TempDir Path temp;

    private ProjectConfig config(String language, Set<String> modules) {
        return new ProjectConfig("api", "ao.demo.api", "21", "modular", "h2", "standard",
                true, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, temp, false,
                "jwt", "bcrypt", "email", false, Duration.ofMinutes(15), Duration.ofDays(7), true,
                "4.2.0", language, modules, Set.of());
    }

    @Test
    void paymentsAndWebhooksGenerateSafeProviderScaffoldsInPortuguese() throws Exception {
        ProjectConfig portuguese = config("pt", Set.of("payments", "webhooks", "idempotency"));
        ProjectModuleGenerator.apply(portuguese, temp);
        GeneratedSourceLocalizer.apply(portuguese, temp);
        Path base = temp.resolve("src/main/java/ao/demo/api/modules");
        String gateway = Files.readString(base.resolve("payments/application/PaymentGateway.java"));
        String payment = Files.readString(base.resolve("payments/infrastructure/UnconfiguredPaymentGateway.java"));
        String paymentService = Files.readString(base.resolve("payments/application/PaymentService.java"));
        String paymentController = Files.readString(base.resolve("payments/api/PaymentController.java"));
        String idempotencyService = Files.readString(base.resolve("idempotency/IdempotencyService.java"));
        String idempotencyEntity = Files.readString(base.resolve("idempotency/IdempotencyRecord.java"));
        String webhook = Files.readString(base.resolve("webhooks/WebhookSignatureVerifier.java"));
        assertTrue(gateway.contains("iniciarPagamento"));
        assertTrue(gateway.contains("Porta do fornecedor:"));
        assertFalse(gateway.contains("Provider port:"));
        assertTrue(payment.contains("PaymentGatewayException"));
        assertTrue(paymentService.contains("idempotency.reivindicar(namespace, idempotencyKey, fingerprint)"));
        assertTrue(paymentService.contains("Chave de idempotência já utilizada"));
        assertTrue(paymentController.contains("@RequestHeader(\"Idempotency-Key\")"));
        assertTrue(paymentController.contains("Principal principal"));
        assertTrue(paymentController.contains("principal.getName()"));
        assertTrue(idempotencyService.contains("repository.saveAndFlush"));
        assertTrue(idempotencyService.contains("MessageDigest.getInstance(\"SHA-256\")"));
        assertTrue(idempotencyService.contains("namespace + \":\" + key"));
        assertTrue(idempotencyService.contains("Só é armazenado um hash SHA-256 com namespace"));
        assertTrue(idempotencyService.contains("A-Za-z0-9._~-"));
        assertTrue(idempotencyEntity.contains("idempotency_key_hash"));
        assertFalse(idempotencyEntity.contains("private String key;"));
        assertTrue(idempotencyService.contains("DataIntegrityViolationException"));
        assertTrue(idempotencyService.contains("Não coloques uma transacção externa"));
        String paymentRequest = Files.readString(base.resolve("payments/domain/PaymentRequest.java"));
        assertTrue(paymentRequest.contains("@NotNull @Positive BigDecimal amount"));
        assertTrue(webhook.contains("HmacSHA256"));
        assertTrue(webhook.contains("MessageDigest.isEqual"));
        String webhookController = Files.readString(base.resolve("webhooks/WebhookController.java"));
        assertTrue(webhookController.contains("X-Webhook-Event-Id"));
        assertTrue(webhookController.contains("eventStore.registarEvento(eventId, payload)"));
        String webhookEventStore = Files.readString(base.resolve("webhooks/WebhookEventStore.java"));
        assertTrue(webhookEventStore.contains("repository.saveAndFlush"));
        assertTrue(webhookEventStore.contains("Armazena apenas o ID do evento"));
        String webhookEvent = Files.readString(base.resolve("webhooks/WebhookEvent.java"));
        assertTrue(webhookEvent.contains("payload_sha256"));
        assertTrue(Files.exists(base.resolve("webhooks/WebhookEventRepository.java")));
        assertTrue(Files.exists(base.resolve("idempotency/IdempotencyService.java")));
        assertTrue(Files.exists(temp.resolve("docs/modules/PAYMENTS.md")));
        assertTrue(paymentService.contains("RETRYABLE_FAILURE"));
        assertTrue(paymentService.contains("UNKNOWN_OUTCOME"));
        assertTrue(paymentService.contains("chaveEstavel"));
        assertTrue(idempotencyEntity.contains("request_fingerprint"));
        assertTrue(idempotencyEntity.contains("expires_at"));
        assertTrue(idempotencyEntity.contains("provider_reference"));
        assertTrue(idempotencyService.contains("reclaimExpired"));
        assertTrue(idempotencyService.contains("FINGERPRINT_CONFLICT"));
        assertTrue(Files.exists(base.resolve("idempotency/IdempotencyStatus.java")));
        assertTrue(webhookEventStore.contains("PayloadFingerprint.fingerprint(payload)"));
        assertTrue(webhookEventStore.contains("DUPLICATE_SAME_PAYLOAD"));
        assertTrue(webhookController.contains("HttpStatus.CONFLICT"));
        assertTrue(Files.exists(base.resolve("webhooks/PayloadFingerprint.java")));
        assertTrue(Files.exists(base.resolve("webhooks/WebhookRegistration.java")));
        assertTrue(Files.exists(temp.resolve("src/test/java/ao/demo/api/modules/payments/PaymentIdempotencyTest.java")));
        assertTrue(Files.exists(temp.resolve("src/test/java/ao/demo/api/modules/webhooks/WebhookIdempotencyTest.java")));
    }

    @Test
    void paymentsPinTheOfficialMavenDistributionAndManagedJsonStarter() throws Exception {
        Files.createDirectories(temp.resolve(".mvn/wrapper"));
        Files.writeString(temp.resolve("pom.xml"),
                "<project><dependencies></dependencies></project>");
        Files.writeString(temp.resolve(".mvn/wrapper/maven-wrapper.properties"),
                "distributionUrl=https\\://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/3.10.3/apache-maven-3.10.3-bin.zip\\n"
                + "wrapperUrl=https\\://repo.maven.apache.org/maven2/org/apache/maven/wrapper/maven-wrapper/3.3.4/maven-wrapper-3.3.4.jar\\n");

        ProjectModuleGenerator.apply(config("en", Set.of("payments")), temp);

        String pom = Files.readString(temp.resolve("pom.xml"));
        String wrapper = Files.readString(temp.resolve(".mvn/wrapper/maven-wrapper.properties"));
        assertTrue(pom.contains("<artifactId>spring-boot-starter-json</artifactId>"));
        assertTrue(wrapper.contains("distributionUrl=https://dlcdn.apache.org/maven/maven-3/3.10.3/binaries/apache-maven-3.10.3-bin.zip"));
        assertTrue(wrapper.contains("wrapperUrl=https\\://repo.maven.apache.org"));
    }

    @Test
    void accountRecoveryUsesHashedShortLivedOneTimeTokensAndOwnershipContract() throws Exception {
        ProjectModuleGenerator.apply(config("pt", Set.of("account-recovery", "resource-ownership")), temp);
        Path base = temp.resolve("src/main/java/ao/demo/api/modules");
        String recovery = Files.readString(base.resolve("accountrecovery/AccountRecoveryService.java"));
        String repository = Files.readString(base.resolve("accountrecovery/AccountRecoveryTokenRepository.java"));
        String ownership = Files.readString(base.resolve("authorization/ResourceOwnershipPolicy.java"));
        assertTrue(recovery.contains("SecureRandom"));
        assertTrue(recovery.contains("MessageDigest.getInstance(\"SHA-256\")"));
        assertTrue(recovery.contains("consumirToken"));
        assertTrue(repository.contains("@Modifying"));
        assertTrue(ownership.contains("podeAceder"));
        assertTrue(Files.exists(temp.resolve("docs/modules/ACCOUNT-RECOVERY.md")));
        assertTrue(Files.exists(temp.resolve("docs/modules/RESOURCE-OWNERSHIP-CHECKLIST.md")));
    }

    @Test
    void supplyChainModuleGeneratesScannersAndDependabot() throws Exception {
        ProjectModuleGenerator.apply(config("en", Set.of("supply-chain-security")), temp);
        String workflow = Files.readString(temp.resolve(".github/workflows/security.yml"));
        String dependabot = Files.readString(temp.resolve(".github/dependabot.yml"));
        assertTrue(workflow.contains("gitleaks/gitleaks-action@v3"));
        assertTrue(workflow.contains("github/codeql-action/init@v4"));
        assertTrue(workflow.contains("aquasecurity/trivy-action@v0.36.0"));
        assertTrue(workflow.contains("cyclonedx"));
        assertTrue(dependabot.contains("package-ecosystem: maven"));
        assertTrue(Files.exists(temp.resolve("SECURITY.md")));
    }

    @Test
    void webAuthnCreatesCredentialAndChallengeContracts() throws Exception {
        ProjectModuleGenerator.apply(config("pt", Set.of("webauthn")), temp);
        Path base = temp.resolve("src/main/java/ao/demo/api/modules/webauthn");
        assertTrue(Files.exists(base.resolve("WebAuthnCredential.java")));
        String challenges = Files.readString(base.resolve("WebAuthnChallengeStore.java"));
        assertTrue(challenges.contains("guardarDesafio"));
        String credential = Files.readString(base.resolve("WebAuthnCredential.java"));
        assertTrue(credential.contains("publicKeyCose"));
        assertTrue(credential.contains("signCount"));
        assertTrue(credential.contains("@Version"));
        assertTrue(Files.exists(temp.resolve("docs/modules/WEBAUTHN.md")));
    }

    @Test
    void paymentScaffoldUsesEnglishMethodsForEnglishProjects() throws Exception {
        ProjectModuleGenerator.apply(config("en", Set.of("payments")), temp);
        Path gateway = temp.resolve("src/main/java/ao/demo/api/modules/payments/application/PaymentGateway.java");
        String source = Files.readString(gateway);
        assertTrue(source.contains("initiatePayment"));
        assertFalse(source.contains("iniciarPagamento"));
    }
}
