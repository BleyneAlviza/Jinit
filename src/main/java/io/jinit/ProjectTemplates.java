package io.jinit;

import io.jinit.domain.ProjectConfig;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Templates de configuração, documentação e scripts do projecto gerado. */
final class ProjectTemplates {
    private ProjectTemplates() {}

    static String applicationDevYml(ProjectConfig c) { return """
            # Perfil de desenvolvimento: activo apenas com SPRING_PROFILES_ACTIVE=development.
            spring:
              datasource:
                url: ${DATABASE_URL:jdbc:h2:mem:app_db;DB_CLOSE_DELAY=-1}
                username: ${DATABASE_USERNAME:sa}
                password: ${DATABASE_PASSWORD:}
              h2:
                console:
                  enabled: true
                  path: /h2-console
                  settings:
                    web-allow-others: false
            jinit:
              security:
                profile: development
            """; }

    static String applicationDockerYml(ProjectConfig c) {
        String header = c.projectLanguage().equalsIgnoreCase("en")
                ? "# Docker profile: active only with SPRING_PROFILES_ACTIVE=docker.\n"
                  + "# Service names are used inside the Compose network, never \"localhost\".\n"
                : "# Perfil docker: activo apenas com SPRING_PROFILES_ACTIVE=docker.\n"
                  + "# Nomes de serviço são usados dentro da rede do Compose, nunca \"localhost\".\n";
        StringBuilder yaml = new StringBuilder(header);
        if (c.database().equals("postgres")) {
            yaml.append("spring:\n  datasource:\n    url: ${DATABASE_URL:jdbc:postgresql://postgres:5432/app_db}\n");
        }
        if (c.usesRedis()) {
            if (c.database().equals("postgres")) yaml.append("  data:\n");
            else yaml.append("spring:\n  data:\n");
            yaml.append("    redis:\n      host: ${REDIS_HOST:redis}\n      port: ${REDIS_PORT:6379}\n      password: ${REDIS_PASSWORD:}\n");
        }
        return yaml.toString();
    }

    static String applicationTestYml(ProjectConfig c) {
        String spring = """
                spring:
                  jackson:
                    deserialization:
                      fail-on-unknown-properties: true
                """;
        if (!c.database().equals("none")) {
            spring += """
                  datasource:
                    url: jdbc:h2:mem:test_db;DB_CLOSE_DELAY=-1
                    driver-class-name: org.h2.Driver
                    username: sa
                    password: ""
                  jpa:
                    hibernate:
                      ddl-auto: create-drop
                """;
        }
        String testComment = c.projectLanguage().equalsIgnoreCase("en")
                ? "# TESTS ONLY: fictitious values, never use them in production."
                : "# APENAS PARA TESTES: valores fictícios, nunca usar em produção.";
        return spring + """
                %s
                jinit:
                  security:
                    profile: %s
                    authentication:
                      enabled: %s
                      strategy: %s
                      identifier: %s
                      rehash-on-success: %s
                    tokens:
                      access-expiration: ${JWT_ACCESS_TTL:%s}
                      refresh-expiration: %s
                    bootstrap-admin:
                      enabled: false
                security:
                  passwords:
                    bcrypt-strength: %d
                  jwt:
                    issuer: https://test.invalid/issuer
                    audience: test-api
                    current-kid: test-key-1
                    current-secret: dHR0dHR0dHR0dHR0dHR0dHR0dHR0dHR0dHR0dHR0dHR0dHR0dHR0dHR0dHR0dHR0dHR0dHR0dHR0dHR0dHR0dA==
                    access-token-ttl: %s
                  cors:
                    allowed-origins: http://localhost:3000
                  rate-limit:
                    enabled: false
                    max-requests: 120
                    window: 1m
                    ban-duration: 15m
                    fail-open: false
                """.formatted(testComment, c.securityProfile(), c.authenticationEnabled(),
                c.authentication().toUpperCase(java.util.Locale.ROOT), c.loginIdentifier(), c.rehashOnSuccess(),
                c.accessTokenTtl(), c.refreshTokenTtl(), c.bcryptStrength(), c.accessTokenTtl());
    }

    static String dockerfile(ProjectConfig c) {
        String build = c.projectLanguage().equalsIgnoreCase("en")
                ? "# Build: docker build -t app-local ."
                : "# Construir: docker build -t app-local .";
        return """
            %s
            FROM maven:3.9-eclipse-temurin-21 AS build
            WORKDIR /workspace
            COPY . .
            RUN mvn -q -DskipTests package

            FROM eclipse-temurin:21-jre-jammy AS runtime
            WORKDIR /app
            RUN groupadd --system app && useradd --system --gid app app
            COPY --from=build /workspace/target/*.jar app.jar
            USER app
            EXPOSE 8080
            ENTRYPOINT ["java", "-jar", "/app/app.jar"]
            """.formatted(build);
    }

    static String dockerignore() { return """
            target/
            .git/
            .env
            .env.*
            !.env.example
            *.log
            .idea/
            .vscode/
            """; }

    static String dockerGuide(ProjectConfig c) {
        if (c.projectLanguage().equalsIgnoreCase("en")) {
            StringBuilder text = new StringBuilder("# Docker — ").append(c.name()).append("\n\n");
            text.append("Generated files: `compose.yaml`, `Dockerfile`, `.dockerignore`, `.env.example`, and `application-docker.yml`.\n\n");
            text.append("## Start services\n\n```bash\n./scripts/bootstrap-env.sh\ndocker compose up -d\nSPRING_PROFILES_ACTIVE=docker ./mvnw spring-boot:run\n```\n\n");
            if (c.usesRedis()) text.append("Redis (`redis:6379` inside the Compose network; `127.0.0.1:6379` from the host) is used by distributed rate limiting.\n");
            if (c.database().equals("postgres")) text.append("PostgreSQL (`postgres:5432` inside the network; `127.0.0.1:5432` from the host) uses DATABASE_USERNAME and DATABASE_PASSWORD.\n");
            if (c.database().equals("h2")) text.append("H2 does not run in a container. In-memory data is lost when the application stops.\n");
            text.append("\nThe application runs on the host and uses `localhost`. When running the application inside Compose, use the `docker` profile and service names such as `redis` and `postgres`.\n");
            text.append("\nA real `.env` file is not versioned. Never commit or share real secrets.\n");
            return text.toString();
        }
        StringBuilder text = new StringBuilder("# Docker — ").append(c.name()).append("\n\n");
        text.append("Ficheiros gerados: `compose.yaml`, `Dockerfile`, `.dockerignore`, `.env.example` e `application-docker.yml`.\n\n");
        text.append("## Arranque\n\n```bash\n./scripts/bootstrap-env.sh\ndocker compose up -d\nSPRING_PROFILES_ACTIVE=docker ./mvnw spring-boot:run\n```\n\n");
        if (c.usesRedis()) text.append("Redis (`redis:6379` no interior da rede; `127.0.0.1:6379` no host) é usado pelo limitador distribuído.\n");
        if (c.database().equals("postgres")) text.append("PostgreSQL (`postgres:5432` na rede; `127.0.0.1:5432` no host) usa as variáveis DATABASE_USERNAME e DATABASE_PASSWORD.\n");
        if (c.database().equals("h2")) text.append("H2 não cria contentor. Os dados em memória desaparecem quando a aplicação para.\n");
        text.append("\nA aplicação na pasta do projecto corre no host e usa `localhost`. Dentro do Compose, use o perfil `docker` para usar os nomes de serviço `redis` e `postgres`.\n");
        text.append("\nNão existe `.env` versionado. Nunca comite segredos reais.\n");
        return text.toString();
    }

    /** Adiciona uma dependência ao POM gerado sem alterar as restantes. */
    static void addMavenDependency(Path root, String group, String artifact, String version) throws IOException {
        Path pom = root.resolve("pom.xml");
        String content = Files.readString(pom);
        String versionLine = version == null || version.isBlank() ? "" : "      <version>" + version + "</version>\n";
        String dependency = "    <dependency>\n      <groupId>" + group + "</groupId>\n      <artifactId>" + artifact
                + "</artifactId>\n" + versionLine + "    </dependency>\n";
        if (!content.contains(artifact)) {
            if (!content.contains("</dependencies>")) {
                throw new IOException("pom.xml não contém um bloco <dependencies> válido; nenhuma alteração foi aplicada.");
            }
            String updated = content.replace("</dependencies>", dependency + "  </dependencies>");
            if (!updated.contains("<artifactId>" + artifact + "</artifactId>")) {
                throw new IOException("Não foi possível inserir a dependência " + artifact + " no pom.xml.");
            }
            Files.writeString(pom, updated);
        }
    }

    static String applicationYml(ProjectConfig c, List<String> dependencies) {
        String datasource = switch (c.database()) {
            case "postgres" -> "  datasource:\n" +
                    "    url: ${DATABASE_URL:jdbc:postgresql://localhost:5432/app_db}\n" +
                    "    username: ${DATABASE_USERNAME:app}\n" +
                    "    password: ${DATABASE_PASSWORD:}\n" +
                    "  jpa:\n" +
                    "    open-in-view: false\n" +
                    "    hibernate:\n" +
                    "      ddl-auto: " + (c.authenticationEnabled() ? "update" : "validate") + "\n" +
                    "    properties:\n" +
                    "      hibernate:\n" +
                    "        jdbc:\n" +
                    "          time_zone: UTC\n";
            case "h2" -> "  datasource:\n" +
                    "    url: ${DATABASE_URL:jdbc:h2:mem:app_db;DB_CLOSE_DELAY=-1}\n" +
                    "    username: ${DATABASE_USERNAME:sa}\n" +
                    "    password: ${DATABASE_PASSWORD:}\n" +
                    "  jpa:\n" +
                    "    open-in-view: false\n" +
                    "    hibernate:\n" +
                    "      ddl-auto: update\n" +
                    "  h2:\n" +
                    "    console:\n" +
                    "      enabled: false\n" +
                    "      settings:\n" +
                    "        web-allow-others: false\n";
            default -> "";
        };
        String redis = c.usesRedis()
                ? "  data:\n    redis:\n      host: ${REDIS_HOST:localhost}\n      port: ${REDIS_PORT:6379}\n      password: ${REDIS_PASSWORD:}\n      timeout: 2s\n"
                : "";
        return """
                server:
                  port: ${PORT:8080}
                  max-http-request-header-size: 8KB
                  shutdown: graceful
                  error:
                    include-message: never
                    include-binding-errors: never
                    include-stacktrace: never
                    include-exception: false

                spring:
                  main:
                    web-application-type: servlet
                  application:
                    name: %s
                %s%s  jackson:
                    deserialization:
                      fail-on-unknown-properties: true
                  lifecycle:
                    timeout-per-shutdown-phase: 20s

                management:
                  endpoints:
                    web:
                      exposure:
                        include: health,info
                  endpoint:
                    health:
                      show-details: never
                  info:
                    env:
                      enabled: false

                jinit:
                  security:
                    profile: %s
                    rate-limit-storage: %s
                    authentication:
                      enabled: %s
                      strategy: %s
                      identifier: %s
                      public-registration: %s
                      rehash-on-success: %s
                    tokens:
                      access-expiration: ${JWT_ACCESS_TTL:%s}
                      refresh-expiration: %s
                      refresh-rotation: true
                      reuse-detection: true
                    bootstrap-admin:
                      enabled: ${BOOTSTRAP_ADMIN_ENABLED:false}
                      username: ${BOOTSTRAP_ADMIN_USERNAME:}
                      email: ${BOOTSTRAP_ADMIN_EMAIL:}
                      password: ${BOOTSTRAP_ADMIN_PASSWORD:}

                security:
                  passwords:
                    bcrypt-strength: ${BCRYPT_STRENGTH:%d}
                  jwt:
                    issuer: ${JWT_ISSUER:https://local.invalid/%s}
                    audience: ${JWT_AUDIENCE:%s}
                    current-kid: ${JWT_CURRENT_KID:v1}
                    current-secret: ${JWT_CURRENT_SECRET:}
                    previous-kid: ${JWT_PREVIOUS_KID:}
                    previous-secret: ${JWT_PREVIOUS_SECRET:}
                    access-token-ttl: ${JWT_ACCESS_TTL:%s}
                  cors:
                    allowed-origins: ${CORS_ALLOWED_ORIGINS:http://localhost:3000,http://localhost:5173}
                  rate-limit:
                    enabled: ${RATE_LIMIT_ENABLED:%s}
                    max-requests: ${RATE_LIMIT_MAX_REQUESTS:%d}
                    window: ${RATE_LIMIT_WINDOW:%s}
                    ban-duration: ${RATE_LIMIT_BAN_DURATION:%s}
                    fail-open: ${RATE_LIMIT_FAIL_OPEN:%s}
                """.formatted(c.name(), datasource, redis, c.securityProfile(),
                c.usesRedis() ? "redis" : c.usesInMemoryRateLimit() ? "memory" : "none",
                c.authenticationEnabled(), c.authentication().toUpperCase(java.util.Locale.ROOT),
                c.loginIdentifier(), c.publicRegistration(), c.rehashOnSuccess(),
                c.accessTokenTtl(), c.refreshTokenTtl(), c.bcryptStrength(),
                c.name(), c.name(), c.accessTokenTtl(), c.rateLimit(), c.rateLimitMaxRequests(), c.rateLimitWindow(),
                c.rateLimitBanDuration(), c.rateLimitFailOpen());
    }

    static String envExample(ProjectConfig c) {
        boolean english = c.projectLanguage().equalsIgnoreCase("en");
        String header = english
                ? "# Copy to .env with: ./scripts/bootstrap-env.sh"
                : "# Copia para .env com: ./scripts/bootstrap-env.sh";
        String redis = c.usesRedis() ? (c.docker()
                ? "REDIS_HOST=localhost\nREDIS_PORT=6379\nREDIS_PASSWORD=GERADO_PELO_SCRIPT\n"
                : "REDIS_HOST=localhost\nREDIS_PORT=6379\nREDIS_PASSWORD=\n") : "";
        String database = c.database().equals("postgres")
                ? "DATABASE_USERNAME=app\nDATABASE_PASSWORD=GERADO_PELO_SCRIPT\n" : "";
        String bootstrap = c.authenticationEnabled()
                ? (english
                    ? "# First startup only; disable this afterwards and remove the password.\n"
                    : "# Apenas no primeiro arranque; desactivar e remover a palavra-passe depois.\n")
                  + "BOOTSTRAP_ADMIN_ENABLED=false\nBOOTSTRAP_ADMIN_USERNAME=\nBOOTSTRAP_ADMIN_EMAIL=\nBOOTSTRAP_ADMIN_PASSWORD=\n"
                : "";
        return """
                %s
                APP_NAME=%s
                PORT=8080
                %sBCRYPT_STRENGTH=%d
                RATE_LIMIT_ENABLED=%s
                RATE_LIMIT_MAX_REQUESTS=%d
                RATE_LIMIT_WINDOW=%s
                RATE_LIMIT_BAN_DURATION=%s
                RATE_LIMIT_FAIL_OPEN=%s
                CORS_ALLOWED_ORIGINS=http://localhost:3000,http://localhost:5173
                JWT_ISSUER=https://local.invalid/%s
                JWT_AUDIENCE=%s
                JWT_CURRENT_KID=v1
                JWT_CURRENT_SECRET=GERADO_PELO_SCRIPT
                JWT_PREVIOUS_KID=
                JWT_PREVIOUS_SECRET=
                JWT_ACCESS_TTL=%s
                %s%s
                """.formatted(header, c.name(), redis, c.bcryptStrength(), c.rateLimit(), c.rateLimitMaxRequests(),
                c.rateLimitWindow(), c.rateLimitBanDuration(), c.rateLimitFailOpen(), c.name(), c.name(),
                c.accessTokenTtl(), database, bootstrap);
    }

    static String compose(ProjectConfig c) {
        if (!c.docker()) return "";
        String redis = c.usesRedis() ? """
                  redis:
                    image: redis:7.4-alpine
                    container_name: ${COMPOSE_PROJECT_NAME:-jinit}-redis
                    restart: unless-stopped
                    command: ["redis-server", "--appendonly", "yes", "--requirepass", "${REDIS_PASSWORD:?Run scripts/bootstrap-env.sh first}"]
                    ports:
                      - "127.0.0.1:6379:6379"
                    volumes:
                      - redis_data:/data
                    healthcheck:
                      test: ["CMD", "redis-cli", "-a", "${REDIS_PASSWORD}", "ping"]
                      interval: 10s
                      timeout: 5s
                      retries: 5
                      start_period: 10s
                """ : "";
        String postgres = c.database().equals("postgres") ? """
                  postgres:
                    image: postgres:17-alpine
                    container_name: ${COMPOSE_PROJECT_NAME:-jinit}-postgres
                    restart: unless-stopped
                    environment:
                      POSTGRES_DB: app_db
                      POSTGRES_USER: ${DATABASE_USERNAME:-app}
                      POSTGRES_PASSWORD: ${DATABASE_PASSWORD:?Run scripts/bootstrap-env.sh first}
                    ports:
                      - "127.0.0.1:5432:5432"
                    volumes:
                      - postgres_data:/var/lib/postgresql/data
                    healthcheck:
                      test: ["CMD-SHELL", "pg_isready -U ${DATABASE_USERNAME:-app} -d app_db"]
                      interval: 10s
                      timeout: 5s
                      retries: 5
                      start_period: 10s
                """ : "";
        String services = redis.isEmpty() && postgres.isEmpty() ? "services: {}\n" : "services:\n" + redis + postgres;
        List<String> volumeNames = new ArrayList<>();
        if (c.usesRedis()) volumeNames.add("  redis_data:");
        if (c.database().equals("postgres")) volumeNames.add("  postgres_data:");
        String volumes = volumeNames.isEmpty() ? "" : "\nvolumes:\n" + String.join("\n", volumeNames) + "\n";
        return services + volumes;
    }

    static String gitignore() { return """
            target/
            .env
            .env.*
            !.env.example
            *.log
            .idea/
            *.iml
            .vscode/
            .DS_Store
            """; }

    static String bootstrapEnv(ProjectConfig c) {
        boolean english = c.projectLanguage().equalsIgnoreCase("en");
        String redisSecret = c.usesRedis() && c.docker()
                ? "            redis_password=\"$(openssl rand -hex 24)\"\n            sed -i \"s|REDIS_PASSWORD=GERADO_PELO_SCRIPT|REDIS_PASSWORD=${redis_password}|\" .env\n"
                : "";
        String dbSecret = c.database().equals("postgres")
                ? "            db_password=\"$(openssl rand -hex 24)\"\n            sed -i \"s|DATABASE_PASSWORD=GERADO_PELO_SCRIPT|DATABASE_PASSWORD=${db_password}|\" .env\n"
                : "";
        String existing = english
                ? ".env already exists; existing secrets are preserved and permissions are set to 600."
                : ".env já existe; mantenho os segredos existentes e garanto permissões 600.";
        String missingExample = english
                ? "Missing .env.example; regenerate the project or restore the file."
                : "Falta .env.example; regenera o projecto ou restaura o ficheiro.";
        String openssl = english ? "Install openssl first." : "Instala o openssl primeiro.";
        String created = english
                ? ".env created with mode 600. Never commit or share it."
                : ".env criado com permissões 600. Não o comites nem o partilhes.";
        return """
                #!/usr/bin/env bash
                set -Eeuo pipefail
                cd "$(dirname "$0")/.."
                umask 077
                if [[ -f .env ]]; then
                  chmod 600 .env
                  echo "%s"
                  exit 0
                fi
                [[ -f .env.example ]] || { echo "%s" >&2; exit 1; }
                command -v openssl >/dev/null 2>&1 || { echo "%s" >&2; exit 1; }
                cp .env.example .env
                chmod 600 .env
                jwt_secret="$(openssl rand -base64 64 | tr -d '\\n')"
                sed -i "s|JWT_CURRENT_SECRET=GERADO_PELO_SCRIPT|JWT_CURRENT_SECRET=${jwt_secret}|" .env
                %s%s            chmod 600 .env
                echo "%s"
                """.formatted(existing, missingExample, openssl, redisSecret, dbSecret, created);
    }

    static String packageProjectScript(ProjectConfig c) {
        boolean english = c.projectLanguage().equalsIgnoreCase("en");
        String missingZip = english ? "Install the zip utility first." : "Instala o utilitário zip primeiro.";
        String done = english ? "Shareable archive created without .env: $output" : "Arquivo criado sem .env: $output";
        return """
            #!/usr/bin/env bash
            set -Eeuo pipefail
            cd "$(dirname "$0")/.."
            command -v zip >/dev/null 2>&1 || { echo "%s" >&2; exit 1; }
            name="$(basename "$PWD")"
            output="../${name}-source.zip"
            tmp="${output}.tmp"
            rm -f "$tmp"
            # Local secrets, builds and Git metadata never enter the shareable archive.
            zip -qr "$tmp" . -x './.env' './.env.*' './.git/*' './target/*' './build/*' './dist/*' './.idea/*' './.vscode/*' './node_modules/*'
            [[ -f .env.example ]] && zip -q "$tmp" .env.example
            mv "$tmp" "$output"
            sha256sum "$output"
            echo "%s"
            """.formatted(missingZip, done);
    }

    static String rotateKeysScript(ProjectConfig c) {
        boolean english = c.projectLanguage().equalsIgnoreCase("en");
        String missingEnv = english ? "Missing .env. Run scripts/bootstrap-env.sh." : "Não existe .env. Executa scripts/bootstrap-env.sh.";
        String openssl = english ? "Install openssl first." : "Instala o openssl primeiro.";
        String emptySecret = english ? "JWT_CURRENT_SECRET is empty." : "JWT_CURRENT_SECRET vazio.";
        String rotated = english ? "New active key: ${new_kid}. The previous key remains valid for already issued tokens."
                : "Nova chave activa: ${new_kid}. A anterior continua válida para tokens já emitidos.";
        String restart = english ? "Restart the application. Remove the previous key only after the last token signed by it expires."
                : "Reinicia a aplicação. Remove a chave anterior apenas depois de expirar o último token assinado por ela.";
        return """
            #!/usr/bin/env bash
            set -Eeuo pipefail
            cd "$(dirname "$0")/.."
            [[ -f .env ]] || { echo "%s" >&2; exit 1; }
            command -v openssl >/dev/null 2>&1 || { echo "%s" >&2; exit 1; }
            old_secret="$(sed -n 's/^JWT_CURRENT_SECRET=//p' .env | head -n1)"
            old_kid="$(sed -n 's/^JWT_CURRENT_KID=//p' .env | head -n1)"
            [[ -n "$old_secret" ]] || { echo "%s" >&2; exit 1; }
            new_secret="$(openssl rand -base64 64 | tr -d '\\n')"
            new_kid="k$(openssl rand -hex 8)"
            sed -i "s|^JWT_PREVIOUS_SECRET=.*|JWT_PREVIOUS_SECRET=${old_secret}|" .env
            sed -i "s|^JWT_PREVIOUS_KID=.*|JWT_PREVIOUS_KID=${old_kid}|" .env
            sed -i "s|^JWT_CURRENT_SECRET=.*|JWT_CURRENT_SECRET=${new_secret}|" .env
            sed -i "s|^JWT_CURRENT_KID=.*|JWT_CURRENT_KID=${new_kid}|" .env
            chmod 600 .env
            echo "%s"
            echo "%s"
            """.formatted(missingEnv, openssl, emptySecret, rotated, restart);
    }

    static String agentsInstructions(ProjectConfig c) {
        if (c.projectLanguage().equalsIgnoreCase("en")) return """
                # AGENTS.md — Mandatory AI agent rules

                This project was generated by jinit. These rules are part of the repository's engineering contract.

                ## Architecture
                - Preserve the selected %s architecture and its dependency direction.
                - Controllers must not access repositories directly or contain business rules.
                - Do not introduce circular dependencies between modules.
                - Do not move or remove security classes without updating tests and `docs/SECURITY-BASELINE.md`.

                ## Security requirements
                - Do not disable Spring Security, JWT validation, CORS, CSP, rate limiting, or validation to make tests pass.
                - Never place secrets, tokens, passwords, or private keys in source code, logs, commits, or real examples.
                - Never concatenate user input into SQL or JPQL. Prefer parameter binding.
                - Validate all external input with Bean Validation and sensible size limits. Validation does not replace authorization.
                - Do not expose stack traces, SQL, internal class names, or configuration details in HTTP responses.
                - Do not render untrusted content as HTML. Apply contextual output encoding in the frontend.
                - Do not trust `X-Forwarded-For` unless a trusted proxy is explicitly configured.
                - Every new endpoint must declare its authorization policy and have allow/deny tests.

                ## Before completing a change
                1. Run `./mvnw verify`.
                2. Add tests for success, error, and predictable abuse paths.
                3. Confirm existing security tests remain active.
                4. Update documentation when security behavior changes.
                5. Explain residual risks; never claim the application is 100%% secure.

                ## Generated baseline
                - Java %s; Spring Boot %s; Maven.
                - Database: %s.
                - Redis is required when the selected rate limiter uses it.
                """.formatted(c.architecture(), c.javaVersion(), c.springBootVersion(), c.database());
        return """
                # AGENTS.md — Regras obrigatórias para agentes de IA

                Este projecto foi gerado por jinit. Estas regras fazem parte do contrato técnico do repositório.

                ## Arquitectura
                - Preserva a arquitectura %s seleccionada e a direcção das dependências.
                - Controllers não podem aceder directamente a repositories nem conter regras de negócio.
                - Não introduzas dependências circulares entre módulos.
                - Não movas nem removas classes de segurança sem actualizar os testes e `docs/SECURITY-BASELINE.md`.

                ## Segurança — não negociar silenciosamente
                - Não desactives Spring Security, validação JWT, CORS, CSP, rate limiting ou validações para fazer um teste passar.
                - Nunca coloques segredos, tokens, passwords ou chaves privadas no código, logs, commits ou exemplos reais.
                - Não uses concatenação de strings para construir SQL/JPQL. Prefere parâmetros vinculados.
                - Valida todos os dados externos com Bean Validation e limites de tamanho. Validação não substitui autorização.
                - Não devolvas stack traces, SQL, nomes internos de classes ou detalhes de configuração em respostas HTTP.
                - Não apresentes conteúdo não confiável como HTML. Usa encoding contextual no frontend.
                - Não confies em `X-Forwarded-For` sem configurar explicitamente um proxy confiável.
                - Cada endpoint novo deve declarar a regra de autorização e ter testes de acesso permitido/negado.

                ## Antes de concluir uma alteração
                1. Executa `./mvnw verify`.
                2. Acrescenta testes para caminhos de sucesso, erro e abuso previsível.
                3. Confirma que os testes de segurança existentes continuam activos.
                4. Actualiza a documentação quando mudares uma regra de segurança.
                5. Explica riscos residuais; nunca declares a aplicação "100%% segura".

                ## Baseline gerada
                - Java %s; Spring Boot %s; Maven.
                - Base de dados: %s.
                - Redis é necessário quando o limitador seleccionado o utiliza.
                """.formatted(c.architecture(), c.javaVersion(), c.springBootVersion(), c.database());
    }

    static String securityPolicy(ProjectConfig c) {
        if (c.projectLanguage().equalsIgnoreCase("en")) return """
                # Security Policy

                ## Reporting a vulnerability
                Do not publish exploitable vulnerability details in public issues. Contact the maintainers privately and include reproduction steps, impact, and affected version.

                ## Security expectations
                - Never commit `.env`, credentials, tokens, or signing keys.
                - Keep dependencies updated and review vulnerability alerts.
                - Run `./mvnw verify` before merging changes.
                - Review authorization, validation, logging, and data exposure for every new endpoint.

                This file is a starting point. Add a private security contact channel before production.
                """;
        return """
                # Política de Segurança

                ## Reportar uma vulnerabilidade
                Não publiques detalhes exploráveis de vulnerabilidades em issues públicas. Contacta os mantenedores em privado e inclui passos de reprodução, impacto e versão afectada.

                ## Expectativas de segurança
                - Nunca comites `.env`, credenciais, tokens ou chaves de assinatura.
                - Mantém as dependências actualizadas e revê alertas de vulnerabilidade.
                - Executa `./mvnw verify` antes de integrar alterações.
                - Revê autorização, validação, logs e exposição de dados em cada endpoint novo.

                Este ficheiro é um ponto de partida. Define um canal privado de contacto de segurança antes de produção.
                """;
    }

    static String securityDocs(ProjectConfig c) {
        String authPt = c.authenticationEnabled() ? """
                ## Autenticação local incluída
                - Registo: `POST /api/auth/register` (política pública: %s).
                - Login: `POST /api/auth/login`.
                - Refresh com rotação: `POST /api/auth/refresh`.
                - Logout: `POST /api/auth/logout`.
                - Perfil autenticado: `GET /api/auth/me`.
                - Exemplo administrativo: `GET /api/admin/ping` (`ROLE_ADMIN`).
                - Codificador de passwords: `%s`.
                - Access token: `%s`; refresh token: `%s`.
                - Os refresh tokens são opacos e armazenados como hashes. A reutilização revoga a família.
                - Desactivar uma conta impede novos logins e revoga refresh tokens; access tokens emitidos permanecem válidos até expirarem.
                """.formatted(c.publicRegistration() ? "activa" : "desactivada; exige ROLE_ADMIN", c.passwordEncoder(), c.accessTokenTtl(), c.refreshTokenTtl()) : """
                ## Autenticação local
                Não foi gerado um fluxo local de registo/login. Os endpoints protegidos exigem bearer JWT emitido por um provedor de identidade configurado pelo projecto.
                """;
        String authEn = c.authenticationEnabled() ? """
                ## Included local authentication
                - Registration: `POST /api/auth/register` (public registration: %s).
                - Login: `POST /api/auth/login`.
                - Rotating refresh: `POST /api/auth/refresh`.
                - Logout: `POST /api/auth/logout`.
                - Authenticated profile: `GET /api/auth/me`.
                - Administrative example: `GET /api/admin/ping` (`ROLE_ADMIN`).
                - Password encoder: `%s`.
                - Access token lifetime: `%s`; refresh token lifetime: `%s`.
                - Refresh tokens are opaque and stored as hashes. Reuse revokes the token family.
                - Disabling an account blocks new logins and revokes refresh tokens; previously issued access tokens remain valid until expiry.
                """.formatted(c.publicRegistration() ? "enabled" : "disabled; ROLE_ADMIN required", c.passwordEncoder(), c.accessTokenTtl(), c.refreshTokenTtl()) : """
                ## Local authentication
                No local registration/login flow was generated. Protected endpoints require a bearer JWT issued by an identity provider configured by the project.
                """;
        if (c.projectLanguage().equalsIgnoreCase("en")) return securityDocsEn(c, authEn);
        return securityDocsPt(c, authPt);
    }

    static String securityDocsPt(ProjectConfig c, String authenticationSection) { return """
            # Baseline de segurança do jinit

            Este starter fornece controlos concretos, mas não garante segurança absoluta. A segurança final depende da lógica de negócio, deploy, frontend, identidade, permissões, dados e operação.

            ## Incluído
            - Spring Security stateless com validação JWT HS512 e autorização por método (`@PreAuthorize`).
            - Codificador de passwords configurado: `%s`.
            - JWT com `kid`, chave activa e chave anterior para rotação.
            - CORS por allowlist; sem wildcard e sem credenciais cross-origin.
            - CSP, `X-Content-Type-Options`, `X-Frame-Options`, HSTS, Referrer-Policy e Permissions-Policy.
            - Rate limit %s; excesso cria bloqueio temporário por IP.
            - Falha do Redis resulta em 503 por padrão (fail-closed) quando o Redis é usado.
            - Actuator limitado a health/info; respostas de erro sem stack traces nem detalhes internos.
            - Segredos por ambiente; `.env` ignorado pelo Git.

            %s
            ## XSS e SQL injection
            Não apresentes conteúdo não confiável como HTML. No frontend usa encoding contextual. Em SQL/JPQL usa parâmetros vinculados; nunca concatentes input do utilizador.

            ## CSRF
            CSRF está desactivado porque o perfil usa bearer tokens no cabeçalho Authorization e sessões stateless. Se mudares para cookies de autenticação, reavalia e activa CSRF com protecção adequada.

            ## IP atrás de proxy
            O filtro usa `request.getRemoteAddr()` e ignora `X-Forwarded-For`. Configura uma rede/proxy confiável no servidor; nunca aceites cabeçalhos de IP arbitrários enviados pelo cliente.

            ## Antes de produção
            - Configurar TLS, proxy confiável, firewall, backups e observabilidade.
            - Substituir `.env` por um gestor de segredos adequado.
            - Configurar migrations de base de dados e evitar `ddl-auto: update` em produção.
            - Rever autorização por recurso, limites de login, auditoria e retenção de dados.
            - Executar testes de integração com Redis/DB, SAST/DAST e revisão independente.
            - MFA, recuperação de password, verificação de email e OAuth2/OIDC não fazem parte deste starter, salvo implementação adicional.
            """.formatted(c.authenticationEnabled() ? c.passwordEncoder() : "não aplicável",
            c.usesRedis() ? "Redis distribuído" : c.usesInMemoryRateLimit() ? "em memória (não distribuído)" : "desactivado", authenticationSection); }

    static String securityDocsEn(ProjectConfig c, String authenticationSection) { return """
            # JInit security baseline

            This starter provides concrete controls but does not guarantee absolute security. Final security depends on business logic, deployment, frontend, identity, permissions, data, and operations.

            ## Included
            - Stateless Spring Security with HS512 JWT validation and method-level authorization (`@PreAuthorize`).
            - Configured password encoder: `%s`.
            - JWT `kid` support with current and previous signing keys for rotation.
            - CORS allowlist; no wildcard and no cross-origin credentials.
            - CSP, `X-Content-Type-Options`, `X-Frame-Options`, HSTS, Referrer-Policy, and Permissions-Policy.
            - Rate limiting: %s; excess requests trigger temporary IP blocking.
            - Redis failures return 503 by default (fail-closed) when Redis is used.
            - Actuator limited to health/info; error responses omit stack traces and internal details.
            - Environment-based secrets; `.env` is ignored by Git.

            %s
            ## XSS and SQL injection
            Never render untrusted content as HTML. Use contextual output encoding in the frontend. Use bound parameters for SQL/JPQL and never concatenate user input.

            ## CSRF
            CSRF is disabled because this baseline uses bearer tokens in the Authorization header and stateless sessions. Re-evaluate and enable CSRF if authentication cookies are introduced.

            ## IP addresses behind a proxy
            The filter uses `request.getRemoteAddr()` and ignores `X-Forwarded-For`. Configure trusted proxies at the server/network level; never trust arbitrary client-supplied IP headers.

            ## Before production
            - Configure TLS, trusted proxies, firewall, backups, and observability.
            - Replace `.env` with an appropriate secrets manager.
            - Configure database migrations and avoid `ddl-auto: update` in production.
            - Review resource-level authorization, login limits, auditing, and data retention.
            - Run Redis/database integration tests, SAST/DAST, and an independent review.
            - MFA, password recovery, email verification, and OAuth2/OIDC are not included unless implemented separately.
            """.formatted(c.authenticationEnabled() ? c.passwordEncoder() : "not applicable",
            c.usesRedis() ? "distributed Redis" : c.usesInMemoryRateLimit() ? "in-memory (not distributed)" : "disabled", authenticationSection); }

    static String manifest(ProjectConfig c, List<String> deps) { return """
            {
              "generator": "jinit",
              "generatorVersion": "%s",
              "name": "%s",
              "packageName": "%s",
              "javaVersion": "%s",
              "springBootVersion": "%s",
              "projectLanguage": "%s",
              "build": "maven",
              "architecture": "%s",
              "database": "%s",
              "docker": %s,
              "security": "spring-security+jwt-hs512",
              "securityProfile": "%s",
              "authentication": "%s",
              "passwordEncoder": "%s",
              "loginIdentifier": "%s",
              "publicRegistration": %s,
              "bcryptStrength": %d,
              "rateLimit": %s,
              "rateLimitMaxRequests": %d,
              "rateLimitWindow": "%s",
              "rateLimitBanDuration": "%s",
              "rateLimitFailOpen": %s,
              "redis": %s,
              "rateLimitStorage": "%s",
              "dependencies": [%s]
            }
            """.formatted(Brand.VERSION, c.name(), c.packageName(), c.javaVersion(), c.springBootVersion(), c.projectLanguage(), c.architecture(), c.database(), c.docker(), c.securityProfile(),
            c.authentication(), c.passwordEncoder(), c.loginIdentifier(), c.publicRegistration(),
            c.bcryptStrength(), c.rateLimit(), c.rateLimitMaxRequests(), c.rateLimitWindow(),
            c.rateLimitBanDuration(), c.rateLimitFailOpen(), c.usesRedis(),
            c.usesRedis() ? "redis" : c.usesInMemoryRateLimit() ? "memory" : "none",
            deps.stream().map(s -> "\"" + s + "\"").reduce((a, b) -> a + ", " + b).orElse("")); }

    static String generatedHelp(ProjectConfig c) {
        if (c.projectLanguage().equalsIgnoreCase("en")) return """
                # Project quick help

                ## Requirements
                - Java %s (JDK, not runtime-only).
                - Internet access for dependency downloads.
                - Redis is required when the selected rate limiter uses Redis.

                ## Run
                The generated `mvnw` and scripts are already executable on Unix.
                ```bash
                ./scripts/bootstrap-env.sh
                set -a && . ./.env && set +a
                ./mvnw verify
                ./mvnw spring-boot:run
                ```

                Read `README.md`, `docs/AUTHENTICATION.md`, and `docs/SECURITY-BASELINE.md` before deployment.
                Never share or commit `.env`.
                """.formatted(c.javaVersion());
        return """
                # Ajuda rápida do projecto

                ## Requisitos
                - Java %s (JDK, não apenas runtime).
                - Acesso à Internet para descarregar dependências.
                - Redis obrigatório quando o limitador seleccionado utiliza Redis.

                ## Executar
                O `mvnw` e os scripts gerados já são executáveis em Unix.
                ```bash
                ./scripts/bootstrap-env.sh
                set -a && . ./.env && set +a
                ./mvnw verify
                ./mvnw spring-boot:run
                ```

                Lê `README.md`, `docs/AUTHENTICATION.md` e `docs/SECURITY-BASELINE.md` antes de publicar.
                Nunca partilhes nem comites `.env`.
                """.formatted(c.javaVersion());
    }

    static String generatedReadme(ProjectConfig c) {
        if (c.projectLanguage().equalsIgnoreCase("en")) return generatedReadmeEn(c);
        return generatedReadmePt(c);
    }

    static String generatedReadmePt(ProjectConfig c) {
        String authentication = c.authenticationEnabled() ? """
                ## Autenticação local
                O projecto inclui registo, login, access tokens JWT, refresh tokens opacos com rotação,
                logout e consulta do utilizador autenticado.

                Endpoints:
                - `POST /api/auth/register`
                - `POST /api/auth/login`
                - `POST /api/auth/refresh`
                - `POST /api/auth/logout`
                - `GET /api/auth/me`
                - `GET /api/admin/ping` (exige ROLE_ADMIN)

                Para criar o primeiro administrador, define temporariamente `BOOTSTRAP_ADMIN_ENABLED=true`,
                `BOOTSTRAP_ADMIN_USERNAME`, `BOOTSTRAP_ADMIN_EMAIL` e `BOOTSTRAP_ADMIN_PASSWORD` (mínimo de
                16 caracteres). Arranca a aplicação uma vez e, depois de confirmar a criação, remove essas
                variáveis e define `BOOTSTRAP_ADMIN_ENABLED=false`. Nunca coloques a palavra-passe no Git.
                O logout revoga refresh tokens; access tokens já emitidos continuam válidos até expirarem.
                """ : """
                ## Autenticação
                A autenticação local está desactivada nesta geração. Os endpoints protegidos
                exigem bearer JWT emitido por um provedor que configures.
                """;
        String dockerStep = c.docker() && (c.usesRedis() || c.database().equals("postgres")) ? "docker compose up -d\n" : "";
        String externalServices = "";
        if (!c.docker() && c.usesRedis()) externalServices += "Redis externo necessário em `${REDIS_HOST}:${REDIS_PORT}`. Configura `REDIS_PASSWORD` conforme o teu servidor Redis.\n";
        if (!c.docker() && c.database().equals("postgres")) externalServices += "PostgreSQL externo necessário. Configura `DATABASE_URL`, `DATABASE_USERNAME` e `DATABASE_PASSWORD`.\n";
        if (c.database().equals("h2")) externalServices += "H2 está configurado em memória para desenvolvimento/testes; os dados perdem-se quando a aplicação termina.\n";
        return """
                # %s — projecto Spring Boot gerado por jinit

                Este projecto foi inicializado com Spring Initializr e recebeu uma baseline de arquitectura e segurança do jinit.

                ## Arranque local
                O `mvnw` e os scripts gerados já são executáveis em Unix.
                ```bash
                ./scripts/bootstrap-env.sh
                %sset -a && . ./.env && set +a
                ./mvnw verify
                ./mvnw spring-boot:run
                ```
                %s
                Verificação pública: `GET http://localhost:8080/api/public/ping`.
                Verificação protegida: `GET http://localhost:8080/api/private/ping` (necessita bearer JWT válido).

                %s
                ## Estrutura
                - `config/security`: autenticação bearer, rotação JWT, CORS, headers e filtros de segurança.
                - `common/exception`: respostas de erro consistentes.
                - `modules`: módulos de aplicação e exemplos de integração.
                - `AGENTS.md`: regras para agentes de IA.
                - `docs/SECURITY-BASELINE.md`: controlos e checklist de segurança.

                Para criar um ZIP partilhável sem `.env`, executa `./scripts/package-project.sh`.

                Escolhas: Java %s, Spring Boot %s, arquitectura %s, base de dados %s, perfil %s.
                Rate limit: %s (máximo %d pedidos / %s; bloqueio %s; Redis %s).
                Codificador de palavra-passe: %s.
                """.formatted(c.name(), dockerStep, externalServices, authentication, c.javaVersion(), c.springBootVersion(),
                c.architecture(), c.database(), c.securityProfile(), c.rateLimit() ? "activo" : "desactivado",
                c.rateLimitMaxRequests(), c.rateLimitWindow(), c.rateLimitBanDuration(),
                c.usesRedis() ? "necessário" : "não necessário", c.authenticationEnabled() ? c.passwordEncoder() : "não aplicável");
    }

    static String generatedReadmeEn(ProjectConfig c) {
        String authentication = c.authenticationEnabled() ? """
                ## Local authentication
                This project includes registration, login, JWT access tokens, opaque rotating refresh tokens,
                logout, and the authenticated-user endpoint.

                Endpoints:
                - `POST /api/auth/register`
                - `POST /api/auth/login`
                - `POST /api/auth/refresh`
                - `POST /api/auth/logout`
                - `GET /api/auth/me`
                - `GET /api/admin/ping` (requires ROLE_ADMIN)

                To create the first administrator, temporarily set `BOOTSTRAP_ADMIN_ENABLED=true`,
                `BOOTSTRAP_ADMIN_USERNAME`, `BOOTSTRAP_ADMIN_EMAIL`, and `BOOTSTRAP_ADMIN_PASSWORD` (at least
                16 characters). Start the application once, verify the account, then remove those variables
                and set `BOOTSTRAP_ADMIN_ENABLED=false`. Never commit the password. Logout revokes refresh tokens;
                already-issued access tokens remain valid until they expire.
                """ : """
                ## Authentication
                Local authentication is disabled in this generated project. Protected endpoints require a
                bearer JWT issued by an identity provider you configure.
                """;
        String dockerStep = c.docker() && (c.usesRedis() || c.database().equals("postgres")) ? "docker compose up -d\n" : "";
        String externalServices = "";
        if (!c.docker() && c.usesRedis()) externalServices += "An external Redis server is required at `${REDIS_HOST}:${REDIS_PORT}`. Configure `REDIS_PASSWORD` to match that server.\n";
        if (!c.docker() && c.database().equals("postgres")) externalServices += "An external PostgreSQL server is required. Configure `DATABASE_URL`, `DATABASE_USERNAME`, and `DATABASE_PASSWORD`.\n";
        if (c.database().equals("h2")) externalServices += "H2 is configured in memory for development and tests; data is lost when the application stops.\n";
        return """
                # %s — Spring Boot project generated by jinit

                This project was initialized with Spring Initializr and received an architecture and security baseline from jinit.

                ## Local startup
                The generated `mvnw` and scripts are already executable on Unix.
                ```bash
                ./scripts/bootstrap-env.sh
                %sset -a && . ./.env && set +a
                ./mvnw verify
                ./mvnw spring-boot:run
                ```
                %s
                Public check: `GET http://localhost:8080/api/public/ping`.
                Protected check: `GET http://localhost:8080/api/private/ping` (requires a valid bearer JWT).

                %s
                ## Structure
                - `config/security`: bearer authentication, JWT rotation, CORS, headers, and security filters.
                - `common/exception`: consistent error responses.
                - `modules`: application modules and integration examples.
                - `AGENTS.md`: instructions for AI coding agents.
                - `docs/SECURITY-BASELINE.md`: controls and security checklist.

                To create a shareable ZIP without `.env`, run `./scripts/package-project.sh`.

                Selected versions: Java %s, Spring Boot %s, architecture %s, database %s, security profile %s.
                Rate limiting: %s (maximum %d requests / %s; ban %s; Redis %s).
                Password encoder: %s.
                """.formatted(c.name(), dockerStep, externalServices, authentication, c.javaVersion(), c.springBootVersion(),
                c.architecture(), c.database(), c.securityProfile(), c.rateLimit() ? "enabled" : "disabled",
                c.rateLimitMaxRequests(), c.rateLimitWindow(), c.rateLimitBanDuration(),
                c.usesRedis() ? "required" : "not required", c.authenticationEnabled() ? c.passwordEncoder() : "not applicable");
    }
}
