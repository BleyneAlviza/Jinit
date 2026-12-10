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
        ProjectModuleGenerator.apply(config("pt", Set.of("payments", "webhooks", "idempotency")), temp);
        Path base = temp.resolve("src/main/java/ao/demo/api/modules");
        String gateway = Files.readString(base.resolve("payments/application/PaymentGateway.java"));
        String payment = Files.readString(base.resolve("payments/infrastructure/UnconfiguredPaymentGateway.java"));
        String webhook = Files.readString(base.resolve("webhooks/WebhookSignatureVerifier.java"));
        assertTrue(gateway.contains("iniciarPagamento"));
        assertTrue(payment.contains("throw new IllegalStateException"));
        String paymentRequest = Files.readString(base.resolve("payments/domain/PaymentRequest.java"));
        assertTrue(paymentRequest.contains("@NotNull @Positive BigDecimal amount"));
        assertTrue(webhook.contains("HmacSHA256"));
        assertTrue(webhook.contains("MessageDigest.isEqual"));
        assertTrue(Files.exists(base.resolve("idempotency/IdempotencyService.java")));
        assertTrue(Files.exists(temp.resolve("docs/modules/PAYMENTS.md")));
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
