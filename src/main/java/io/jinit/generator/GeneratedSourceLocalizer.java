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
            Map.entry("Arquitectura modular por packages num único módulo Maven; não é JPMS (sem module-info).", "Package-modular architecture in a single Maven module; not JPMS (no module-info)."),
            Map.entry("Exemplo mínimo de endpoint; substitui-o pela regra de negócio real.", "Minimal endpoint example; replace it with real business logic."),
            Map.entry("Serviço de exemplo; mantém a lógica de aplicação fora do controller.", "Example service; keep application logic outside the controller."),
            Map.entry("Contrato de acesso a dados: liga-o à tecnologia de persistência escolhida.", "Data-access contract: connect it to the selected persistence technology."),
            Map.entry("Modelo simples de exemplo; adiciona mapeamento JPA quando necessário.", "Simple example model; add JPA mapping when required."),
            Map.entry("DTO de entrada. Não uses este tipo como entidade de persistência.", "Input DTO. Do not use this type as a persistence entity."),
            Map.entry("Conversão explícita entre entrada HTTP e modelo interno.", "Explicit conversion between HTTP input and the internal model."),
            Map.entry("Excepção de domínio de exemplo; não exponhas detalhes internos na resposta HTTP.", "Example domain exception; do not expose internal details in HTTP responses."),
            Map.entry("Ponto de composição para beans específicos desta aplicação.", "Composition point for application-specific beans."),
            Map.entry("PENDING não prova que o dinheiro foi recebido.", "PENDING is not proof that money was received."),
            Map.entry("Porta do fornecedor: implementa um adapter para o gateway de pagamento escolhido.", "Provider port: implement an adapter for the chosen payment gateway."),
            Map.entry("Predefinição segura: nunca indica sucesso sem uma integração real com o fornecedor.", "Safe default: never reports a payment as successful without a provider integration."),
            Map.entry("HMAC-SHA256 + tolerância temporal. Usa exactamente o formato de assinatura exigido pelo fornecedor.", "HMAC-SHA256 + timestamp tolerance. Match the exact signing format required by the provider."),
            Map.entry("Valida apenas a autenticidade. A conclusão do pagamento exige reconciliação com o fornecedor.", "Validates authenticity only. Payment completion still requires provider reconciliation."),
            Map.entry("Os contratos de repositório do Spring Data permanecem em inglês.", "Spring Data repository contracts remain in English."),
            Map.entry("Armazena apenas o ID do evento e o hash do payload; nunca persiste o payload do fornecedor nem dados pessoais.", "Stores only the event ID and payload hash; never persists provider payloads or personal data."),
            Map.entry("Uma chave primária única torna a inserção uma operação de reserva atómica.", "A unique primary key makes the insert the atomic claim operation."),
            Map.entry("Não coloques uma transacção externa neste método: uma inserção duplicada", "Do not put an outer transaction around this method: a duplicate insert"),
            Map.entry("tem de ser revertida independentemente antes de ser indicada como chave existente.", "must roll back independently before it is reported as an existing key."),
            Map.entry("Só é armazenado um hash SHA-256 com namespace; a chave do cliente nunca é persistida.", "Only a namespaced SHA-256 digest is stored; the client key is never persisted."),
            Map.entry("Adapter de desenvolvimento. Nunca regista o conteúdo da mensagem nem credenciais.", "Development adapter. It never logs message content or credentials."),
            Map.entry("Nunca passes passwords, tokens, credenciais de pagamento ou dados pessoais em bruto para este adapter de auditoria.", "Never pass passwords, tokens, payment credentials or raw personal data to this audit adapter."),
            Map.entry("Apenas allowlist exacta de hostname; adiciona validação DNS/faixas IP e redirects antes de produção.", "Exact hostname allowlist only; add DNS/IP-range pinning and redirect validation before production use."),
            Map.entry("Implementa provisionamento RFC 6238, prevenção de replay e códigos de recuperação antes de activar MFA.", "Implement RFC 6238 provisioning, replay prevention and recovery codes before enabling MFA."),
            Map.entry("Integra um fornecedor validado de verificação de passwords expostas; nunca envies nem registes passwords em texto claro.", "Integrate a vetted breach-check provider; never send or log plaintext passwords."),
            Map.entry("Implementa este contrato com cifragem autenticada e uma chave envelope gerida por KMS/Vault.", "Back this contract with authenticated encryption and a KMS/Vault-managed envelope key."),
            Map.entry("Eventos de auditoria estruturados. Nunca regista segredos, tokens, hashes ou corpos dos pedidos.", "Structured audit events. Never logs secrets, tokens, hashes or request bodies."),
            Map.entry("Refresh tokens opacos: 256 bits de aleatoriedade; apenas os hashes SHA-256 são armazenados.", "Opaque refresh tokens: 256 bits of randomness, only SHA-256 hashes are stored."),
            Map.entry("Revoga a família completa na transacção do chamador.", "Revokes the complete family in the caller transaction."),
            Map.entry("O registo do token fica bloqueado numa única transacção. Um refresh concorrente aguarda,", "The token row is locked inside one transaction. A concurrent refresh waits,"),
            Map.entry("observa a rotação confirmada, revoga a família e só é rejeitado", "observes the committed rotation, revokes the family, and is rejected only"),
            Map.entry("depois de a revogação estar confirmada.", "after that revocation has committed."),
            Map.entry("Nunca aceita roles: o registo público não pode atribuir permissões privilegiadas.", "Never accepts roles: public registration cannot assign privileged roles."),
            Map.entry("Erro genérico de autenticação: as mensagens nunca revelam qual identificador falhou.", "Generic authentication error: messages never reveal which identifier failed."),
            Map.entry("Hashes com prefixo permitem migrar futuramente o codificador sem invalidar passwords existentes.", "Prefixed hashes allow future encoder migration without invalidating existing passwords."),
            Map.entry("Bootstrap de utilização única, controlado exclusivamente por configuração explícita do ambiente.", "One-time bootstrap controlled exclusively by explicit environment configuration."),
            Map.entry("Modelo de domínio puro: sem persistência nem anotações de frameworks.", "Pure domain model: no persistence or framework annotations."),
            Map.entry("Só são armazenados hashes. O token original é devolvido uma vez e nunca é persistido.", "Only hashes are stored. The raw token is returned once and never persisted."),
            Map.entry("Persiste o evento de forma idempotente e faz a reconciliação server-to-server com o fornecedor.", "Persist the event idempotently and reconcile with the provider server-to-server."),
            Map.entry("Aplica esta política em todos os endpoints e casos de uso que acedem a recursos.", "Apply this policy in every resource endpoint/use case."),
            Map.entry("Um contrato, por si só, não impede IDOR; quem chama deve fornecer o utilizador autenticado", "A contract alone does not prevent IDOR; callers must pass the authenticated subject"),
            Map.entry("e o proprietário obtido da base de dados, nunca um owner ID confiado ao pedido.", "and the owner loaded from the database, never an owner ID trusted from the request."),
            Map.entry("Gera um token opaco de utilização única. Entrega-o através de um canal externo previamente verificado.", "Produces an opaque one-time token. Deliver it through a verified out-of-band channel."),
            Map.entry("O token original é devolvido uma única vez e nunca deve ser registado nem armazenado.", "The raw token is returned once and must never be logged or stored."),
            Map.entry("Consumir o token não altera, por si só, a password nem comprova a identidade de quem faz o pedido.", "Consuming the token does not itself reset a password or prove the requester identity."),
            Map.entry("Os dados de credenciais são sensíveis; guarda apenas material de chave pública e cifra os metadados quando adequado.", "Credential material is sensitive; store public-key material only and encrypt metadata where appropriate."),
            Map.entry("Os métodos de repositório Spring Data permanecem em inglês por convenção do framework.", "Spring Data repository methods remain in English by framework convention."),
            Map.entry("Implementa um armazenamento temporário de utilização única (preferencialmente Redis) e consome os desafios de forma atómica.", "Implement as a one-time, short-lived store (prefer Redis) and consume challenges atomically."),
            Map.entry("// O filtro é inserido abaixo na cadeia do Spring Security; evita registo duplicado no servlet.", "// The filter is inserted into Spring Security's chain below; prevent duplicate servlet registration."),
            Map.entry("// CSRF só é desactivado porque esta base é stateless e usa bearer tokens,", "// CSRF is disabled only because this starter is stateless and uses bearer tokens,"),
            Map.entry("// nunca cookies do browser para autenticação. Reactiva CSRF se usares autenticação por cookies.", "// never browser cookies for authentication. Re-enable CSRF for cookie-based auth."),
            Map.entry("// Regista apenas o tipo da excepção; nunca exponhas stack traces ou detalhes SQL aos clientes.", "// Log only the exception type here; never expose stack traces or SQL details to clients."),
            Map.entry("// Não devolvas dados não confiáveis como HTML. Este endpoint apenas confirma dados válidos.", "// Do not echo untrusted input as HTML. This endpoint only acknowledges valid input."),
            Map.entry("* Protege contra remoção acidental ou contorno da baseline gerada.", "* Guardrail against accidental deletion or bypass of the generated baseline."),
            Map.entry("* Este é intencionalmente um teste da estrutura do código, não substitui uma revisão de segurança.", "* This is intentionally a source-structure test, not a substitute for security review."),
            Map.entry("/** Só são armazenados hashes. O token original é devolvido uma vez e nunca é persistido. */", "/** Only hashes are stored. The raw token is returned once and never persisted. */"),
            Map.entry("/** Nunca aceita roles: o registo público não pode atribuir permissões privilegiadas. */", "/** Never accepts roles: public registration cannot assign privileged roles. */"),
            Map.entry("/** Erro genérico de autenticação: as mensagens nunca revelam qual identificador falhou. */", "/** Generic authentication error: messages never reveal which identifier failed. */"),
            Map.entry("/** Modelo de domínio puro: sem persistência nem anotações de frameworks. */", "/** Pure domain model: no persistence or framework annotations. */"),
            Map.entry("/** Modelo de domínio puro: só são guardados hashes. O token original é devolvido uma vez e nunca é persistido. */", "/** Pure domain model: only hashes are stored. The raw token is returned once and never persisted. */"),
            Map.entry("/** Porta de saída: a aplicação define o contrato e a infraestrutura fornece o adapter. */", "/** Output port: the application owns the contract, infrastructure provides the adapter. */"),
            Map.entry("/** Porta de saída: o bloqueio pertence ao adapter de persistência, não ao domínio. */", "/** Output port: locking is part of the persistence adapter, not the domain. */"),
            Map.entry("/** Configuração simples usada quando o Docker está desactivado. */", "/** Flat configuration used when Docker is disabled. */"),
            Map.entry("/** Equivalente Windows de bootstrap-env.sh. Usa bytes aleatórios criptográficos e ACL exclusiva do utilizador. */", "/** Windows equivalent of bootstrap-env.sh. Uses cryptographic random bytes and a user-only ACL. */"),
            Map.entry("/** Equivalente Windows de rotate-jwt-keys.sh; os segredos originais nunca são apresentados. */", "/** Windows equivalent of rotate-jwt-keys.sh; raw secrets are never printed. */"),
            Map.entry("/** Cria um arquivo do código-fonte no Windows sem incluir segredos locais. */", "/** Creates a source archive without local secrets on Windows. */")
    );

    private static final Map<String, String> TO_PORTUGUESE = TO_ENGLISH.entrySet().stream()
            .collect(java.util.stream.Collectors.toUnmodifiableMap(Map.Entry::getValue, Map.Entry::getKey));

    private GeneratedSourceLocalizer() { }

    public static void apply(ProjectConfig config, Path root) throws IOException {
        Path javaRoot = root.resolve("src/main/java").resolve(config.packageName().replace('.', '/'));
        if (!Files.isDirectory(javaRoot)) return;
        Map<String, String> translations = config.projectLanguage().equalsIgnoreCase("pt") ? TO_PORTUGUESE : TO_ENGLISH;
        Path testRoot = root.resolve("src/test/java").resolve(config.packageName().replace('.', '/'));
        for (Path sourceRoot : java.util.List.of(javaRoot, testRoot)) {
            if (!Files.isDirectory(sourceRoot)) continue;
            try (var files = Files.walk(sourceRoot)) {
                for (Path file : files.filter(Files::isRegularFile).filter(p -> p.toString().endsWith(".java")).toList()) {
                    String source = Files.readString(file);
                    for (Map.Entry<String, String> entry : translations.entrySet()) {
                        source = source.replace(entry.getKey(), entry.getValue());
                    }
                    Files.writeString(file, source);
                }
            }
        }
        if (config.projectLanguage().equalsIgnoreCase("pt")) {
            localizeBusinessMethodsToPortuguese(config, javaRoot);
            localizeAuthenticationMethods(javaRoot, testRoot);
        }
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

    private static void localizeAuthenticationMethods(Path mainRoot, Path testRoot) throws IOException {
        replaceNamed(mainRoot, "AuthService.java", "public UserResponse register(", "public UserResponse registar(");
        replaceNamed(mainRoot, "AuthService.java", "public AuthResponse login(", "public AuthResponse iniciarSessao(");
        replaceNamed(mainRoot, "AuthService.java", "public AuthResponse refresh(", "public AuthResponse renovarSessao(");
        replaceNamed(mainRoot, "AuthService.java", "public void logout(", "public void terminarSessao(");
        replaceNamed(mainRoot, "AuthService.java", "public UserResponse me(", "public UserResponse obterUtilizadorAutenticado(");
        replaceNamed(mainRoot, "AuthService.java", "findByIdentifier(", "procurarPorIdentificador(");
        replaceNamed(mainRoot, "AuthService.java", "normalize(", "normalizar(");
        replaceNamed(mainRoot, "AuthService.java", "response(", "criarResposta(");
        replaceNamed(mainRoot, "AuthService.java",
                "private record RefreshOutcome(AuthResponse response, boolean isRejected)",
                "private record RefreshOutcome(AuthResponse resposta, boolean rejeitado)");
        replaceNamed(mainRoot, "AuthService.java",
                "static RefreshOutcome success(AuthResponse response)",
                "static RefreshOutcome sucesso(AuthResponse resposta)");
        replaceNamed(mainRoot, "AuthService.java", "static RefreshOutcome rejected()", "static RefreshOutcome recusado()");
        replaceNamed(mainRoot, "AuthService.java", "new RefreshOutcome(response, false)", "new RefreshOutcome(resposta, false)");
        replaceNamed(mainRoot, "AuthService.java", "RefreshOutcome.success(", "RefreshOutcome.sucesso(");
        replaceNamed(mainRoot, "AuthService.java", "RefreshOutcome.rejected()", "RefreshOutcome.recusado()");
        replaceNamed(mainRoot, "AuthService.java", "outcome.criarResposta()", "outcome.resposta()");
        replaceNamed(mainRoot, "AuthService.java", "outcome.isRejected()", "outcome.rejeitado()");
        replaceNamed(mainRoot, "AuthService.java", "toResponse(", "converterResposta(");
        replaceNamed(mainRoot, "AuthService.java", "AuthService::toResponse", "AuthService::converterResposta");
        replaceNamed(mainRoot, "AuthService.java", "AuthException::revoked", "AuthException::tokenRevogado");
        replaceNamed(mainRoot, "AuthService.java", "audit.registrationSucceeded(", "audit.registoConcluido(");
        replaceNamed(mainRoot, "AuthService.java", "audit.registrationRejected(", "audit.registoRejeitado(");
        replaceNamed(mainRoot, "AuthService.java", "audit.loginSucceeded(", "audit.sessaoIniciada(");
        replaceNamed(mainRoot, "AuthService.java", "audit.loginFailed(", "audit.falhaInicioSessao(");
        replaceNamed(mainRoot, "AuthService.java", "audit.refreshRotated(", "audit.renovacaoRotacionada(");
        replaceNamed(mainRoot, "AuthService.java", "audit.reuseDetected(", "audit.reutilizacaoDetectada(");
        replaceNamed(mainRoot, "AuthService.java", "audit.refreshRejected(", "audit.renovacaoRejeitada(");
        replaceNamed(mainRoot, "AuthService.java", "audit.logout(", "audit.sessaoTerminada(");
        replaceNamed(mainRoot, "AuthService.java", "refreshTokenService.newFamilyId(", "refreshTokenService.novoIdFamilia(");
        replaceNamed(mainRoot, "AuthService.java", "refreshTokenService.issue(", "refreshTokenService.emitir(");
        replaceNamed(mainRoot, "AuthService.java", "refreshTokenService.hash(", "refreshTokenService.calcularHash(");
        replaceNamed(mainRoot, "AuthService.java", "refreshTokenService.revokeFamily(", "refreshTokenService.revogarFamilia(");
        replaceNamed(mainRoot, "AuthService.java", "refreshTokenService.revokeAllForUser(", "refreshTokenService.revogarTodosDoUtilizador(");
        replaceNamed(mainRoot, "AuthService.java", "AuthException.invalidCredentials(", "AuthException.credenciaisInvalidas(");
        replaceNamed(mainRoot, "AuthService.java", "AuthException.conflict(", "AuthException.conflito(");
        replaceNamed(mainRoot, "AuthService.java", "AuthException.revoked(", "AuthException.tokenRevogado(");

        replaceNamed(mainRoot, "AuthController.java", "ResponseEntity<UserResponse> register(", "ResponseEntity<UserResponse> registar(");
        replaceNamed(mainRoot, "AuthController.java", "AuthResponse login(", "AuthResponse iniciarSessao(");
        replaceNamed(mainRoot, "AuthController.java", "AuthResponse refresh(", "AuthResponse renovarSessao(");
        replaceNamed(mainRoot, "AuthController.java", "ResponseEntity<Void> logout(", "ResponseEntity<Void> terminarSessao(");
        replaceNamed(mainRoot, "AuthController.java", "UserResponse me(", "UserResponse obterUtilizadorAutenticado(");
        replaceNamed(mainRoot, "AuthController.java", "service.register(", "service.registar(");
        replaceNamed(mainRoot, "AuthController.java", "service.login(", "service.iniciarSessao(");
        replaceNamed(mainRoot, "AuthController.java", "service.refresh(", "service.renovarSessao(");
        replaceNamed(mainRoot, "AuthController.java", "service.logout(", "service.terminarSessao(");
        replaceNamed(mainRoot, "AuthController.java", "service.me(", "service.obterUtilizadorAutenticado(");
        replaceNamed(mainRoot, "AdminController.java", " ping()", " verificarEstadoAdmin()");

        replaceNamed(mainRoot, "SecurityAuditLogger.java", "registrationSucceeded(", "registoConcluido(");
        replaceNamed(mainRoot, "SecurityAuditLogger.java", "registrationRejected(", "registoRejeitado(");
        replaceNamed(mainRoot, "SecurityAuditLogger.java", "loginSucceeded(", "sessaoIniciada(");
        replaceNamed(mainRoot, "SecurityAuditLogger.java", "loginFailed(", "falhaInicioSessao(");
        replaceNamed(mainRoot, "SecurityAuditLogger.java", "refreshRotated(", "renovacaoRotacionada(");
        replaceNamed(mainRoot, "SecurityAuditLogger.java", "reuseDetected(", "reutilizacaoDetectada(");
        replaceNamed(mainRoot, "SecurityAuditLogger.java", "refreshRejected(", "renovacaoRejeitada(");
        replaceNamed(mainRoot, "SecurityAuditLogger.java", "logout(", "sessaoTerminada(");
        replaceNamed(mainRoot, "SecurityAuditLogger.java", "authorizationDenied(", "autorizacaoNegada(");

        replaceNamed(mainRoot, "RefreshTokenService.java", "IssuedToken issue(", "IssuedToken emitir(");
        replaceNamed(mainRoot, "RefreshTokenService.java", "revokeFamily(", "revogarFamilia(");
        replaceNamed(mainRoot, "RefreshTokenService.java", "revokeAllForUser(", "revogarTodosDoUtilizador(");
        replaceNamed(mainRoot, "RefreshTokenService.java", "String hash(", "String calcularHash(");
        replaceNamed(mainRoot, "RefreshTokenService.java", "hash(raw)", "calcularHash(raw)");
        replaceNamed(mainRoot, "RefreshTokenService.java", "revoke(", "revogar(");
        replaceNamed(mainRoot, "RefreshTokenService.java", "newFamilyId(", "novoIdFamilia(");

        replaceNamed(mainRoot, "AuthException.java", "status()", "estado()");
        replaceNamed(mainRoot, "AuthException.java", "code()", "codigo()");
        replaceNamed(mainRoot, "AuthException.java", "invalidCredentials()", "credenciaisInvalidas()");
        replaceNamed(mainRoot, "AuthException.java", "conflict(", "conflito(");
        replaceNamed(mainRoot, "AuthException.java", "revoked()", "tokenRevogado()");
        replaceNamed(mainRoot, "AuthExceptionHandler.java", "ex.status()", "ex.estado()");
        replaceNamed(mainRoot, "AuthExceptionHandler.java", "ex.code()", "ex.codigo()");

        replaceInTree(testRoot, "service.register(", "service.registar(");
        replaceInTree(testRoot, "service.login(", "service.iniciarSessao(");
        replaceInTree(testRoot, "service.refresh(", "service.renovarSessao(");
        replaceInTree(testRoot, "service.logout(", "service.terminarSessao(");
        replaceInTree(testRoot, "service.me(", "service.obterUtilizadorAutenticado(");
    }

    private static void replaceNamed(Path root, String fileName, String oldValue, String newValue) throws IOException {
        if (!Files.isDirectory(root)) return;
        try (var files = Files.walk(root)) {
            Path file = files.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().equals(fileName))
                    .findFirst().orElse(null);
            if (file != null) replace(file, oldValue, newValue);
        }
    }

    private static void replaceInTree(Path root, String oldValue, String newValue) throws IOException {
        if (!Files.isDirectory(root)) return;
        try (var files = Files.walk(root)) {
            for (Path file : files.filter(Files::isRegularFile)
                    .filter(path -> path.toString().endsWith(".java")).toList()) {
                replace(file, oldValue, newValue);
            }
        }
    }

    private static void replace(Path file, String oldValue, String newValue) throws IOException {
        if (!Files.isRegularFile(file)) return;
        Files.writeString(file, Files.readString(file).replace(oldValue, newValue));
    }
}
