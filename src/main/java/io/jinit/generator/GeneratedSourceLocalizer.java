package io.jinit.generator;

import io.jinit.domain.ProjectConfig;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/** Localiza nomes de métodos de aplicação e comentários sem renomear contratos exigidos por frameworks. */
public final class GeneratedSourceLocalizer {
    private static final Map<String, String> TO_ENGLISH = Map.ofEntries(
            Map.entry("Camada de aplicação: os controllers delegam casos de uso para serviços.", "Application layer: controllers delegate use cases to services."),
            Map.entry("Porta de saída: a implementação de infraestrutura depende desta interface.", "Output port: infrastructure implementations depend on this interface."),
            Map.entry("Marca a fronteira de composição; HealthService é injectado pela porta de entrada.", "Marks the composition boundary; HealthService is injected through the inbound port."),
            Map.entry("Exemplo de adaptador de infraestrutura; a regra de negócio não depende dele.", "Infrastructure adapter example; business rules do not depend on it."),
            Map.entry("Tipos partilhados; os módulos funcionais são escolhidos separadamente no assistente.", "Shared types; functional modules are selected separately in the wizard."),
            Map.entry("Exemplo mínimo de endpoint; substitui-o pela regra de negócio real.", "Minimal endpoint example; replace it with real business logic."),
            Map.entry("Serviço de exemplo; mantém a lógica de aplicação fora do controller.", "Example service; keep application logic outside the controller."),
            Map.entry("Contrato de acesso a dados: liga-o à tecnologia de persistência escolhida.", "Data-access contract: connect it to the selected persistence technology."),
            Map.entry("Modelo simples de exemplo; adiciona mapeamento JPA quando necessário.", "Simple example model; add JPA mapping when required."),
            Map.entry("DTO de entrada. Não uses este tipo como entidade de persistência.", "Input DTO. Do not use this type as a persistence entity."),
            Map.entry("Conversão explícita entre entrada HTTP e modelo interno.", "Explicit conversion between HTTP input and the internal model."),
            Map.entry("Excepção de domínio de exemplo; não exponhas detalhes internos na resposta HTTP.", "Example domain exception; do not expose internal details in HTTP responses."),
            Map.entry("Ponto de composição para beans específicos desta aplicação.", "Composition point for application-specific beans."),
            Map.entry("PENDING is not proof that money was received.", "PENDING não prova que o dinheiro foi recebido."),
            Map.entry("Provider port: implement an adapter for the chosen payment gateway.", "Porta do fornecedor: implementa um adapter para o gateway de pagamento escolhido."),
            Map.entry("Safe default: never reports a payment as successful without a provider integration.", "Predefinição segura: nunca indica sucesso sem uma integração real com o fornecedor."),
            Map.entry("HMAC-SHA256 + timestamp tolerance. Match the exact signing format required by the provider.", "HMAC-SHA256 + tolerância temporal. Usa exactamente o formato de assinatura exigido pelo fornecedor."),
            Map.entry("Validates authenticity only. Payment completion still requires provider reconciliation.", "Valida apenas a autenticidade. A conclusão do pagamento exige reconciliação com o fornecedor."),
            Map.entry("Spring Data repository contracts remain in English.", "Os contratos de repositório do Spring Data permanecem em inglês."),
            Map.entry("Development adapter. It never logs message content or credentials.", "Adapter de desenvolvimento. Nunca regista o conteúdo da mensagem nem credenciais."),
            Map.entry("Never pass passwords, tokens, payment credentials or raw personal data to this audit adapter.", "Nunca passes passwords, tokens, credenciais de pagamento ou dados pessoais em bruto para este adapter de auditoria."),
            Map.entry("Exact hostname allowlist only; add DNS/IP-range pinning and redirect validation before production use.", "Apenas allowlist exacta de hostname; adiciona validação DNS/faixas IP e redirects antes de produção."),
            Map.entry("Implement RFC 6238 provisioning, replay prevention and recovery codes before enabling MFA.", "Implementa provisionamento RFC 6238, prevenção de replay e códigos de recuperação antes de activar MFA."),
            Map.entry("Integrate a vetted breach-check provider; never send or log plaintext passwords.", "Integra um fornecedor validado de verificação de passwords expostas; nunca envies nem registes passwords em texto claro."),
            Map.entry("Back this contract with authenticated encryption and a KMS/Vault-managed envelope key.", "Implementa este contrato com cifragem autenticada e uma chave envelope gerida por KMS/Vault.")
    );

    private static final Map<String, String> TO_PORTUGUESE = TO_ENGLISH.entrySet().stream()
            .collect(java.util.stream.Collectors.toUnmodifiableMap(Map.Entry::getValue, Map.Entry::getKey));

    private GeneratedSourceLocalizer() { }

    public static void apply(ProjectConfig config, Path root) throws IOException {
        Path javaRoot = root.resolve("src/main/java").resolve(config.packageName().replace('.', '/'));
        if (!Files.isDirectory(javaRoot)) return;
        Map<String, String> translations = config.projectLanguage().equalsIgnoreCase("pt") ? TO_PORTUGUESE : TO_ENGLISH;
        try (var files = Files.walk(javaRoot)) {
            for (Path file : files.filter(Files::isRegularFile).filter(p -> p.toString().endsWith(".java")).toList()) {
                String source = Files.readString(file);
                for (Map.Entry<String, String> entry : translations.entrySet()) {
                    source = source.replace(entry.getKey(), entry.getValue());
                }
                Files.writeString(file, source);
            }
        }
        if (config.projectLanguage().equalsIgnoreCase("pt")) localizeBusinessMethodsToPortuguese(config, javaRoot);
    }

    private static void localizeBusinessMethodsToPortuguese(ProjectConfig config, Path root) throws IOException {
        switch (config.architecture()) {
            case "layered" -> {
                replace(root.resolve("modules/system/SystemService.java"), "status()", "obterEstado()");
                replace(root.resolve("modules/system/port/SystemGateway.java"), "readStatus()", "lerEstado()");
            }
            case "hexagonal" -> {
                replace(root.resolve("application/port/in/HealthQuery.java"), "execute()", "executar()");
                replace(root.resolve("application/port/out/HealthGateway.java"), "read()", "ler()");
                replace(root.resolve("application/service/HealthService.java"), "execute()", "executar()");
                replace(root.resolve("application/service/HealthService.java"), "gateway.read()", "gateway.ler()");
                replace(root.resolve("infrastructure/adapter/in/web/HealthController.java"), "health()", "obterEstado()");
                replace(root.resolve("infrastructure/adapter/in/web/HealthController.java"), "query.execute()", "query.executar()");
                replace(root.resolve("infrastructure/adapter/out/health/InMemoryHealthGateway.java"), "read()", "ler()");
            }
            case "clean" -> {
                replace(root.resolve("application/usecase/HealthUseCase.java"), "status()", "obterEstado()");
                replace(root.resolve("application/service/HealthService.java"), "status()", "obterEstado()");
                replace(root.resolve("infrastructure/persistence/InMemoryHealthRepository.java"), "readStatus()", "lerEstado()");
                replace(root.resolve("presentation/HealthController.java"), "health()", "obterEstado()");
                replace(root.resolve("presentation/HealthController.java"), "useCase.status()", "useCase.obterEstado()");
            }
            default -> { }
        }
    }

    private static void replace(Path file, String oldValue, String newValue) throws IOException {
        if (!Files.isRegularFile(file)) return;
        Files.writeString(file, Files.readString(file).replace(oldValue, newValue));
    }
}
