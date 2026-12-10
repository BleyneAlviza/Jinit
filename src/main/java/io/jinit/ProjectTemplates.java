package io.jinit;

import io.jinit.domain.ProjectConfig;
import java.io.IOException;
import java.util.ArrayList;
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
            ARG JAVA_VERSION=%s
            FROM maven:3.9-eclipse-temurin-${JAVA_VERSION} AS build
            WORKDIR /workspace
            COPY . .
            RUN mvn -q -DskipTests package

            FROM eclipse-temurin:${JAVA_VERSION}-jre AS runtime
            WORKDIR /app
            RUN groupadd --system app && useradd --system --gid app app
            COPY --from=build /workspace/target/*.jar app.jar
            USER app
            EXPOSE 8080
            ENTRYPOINT ["java", "-jar", "/app/app.jar"]
            """.formatted(build, c.javaVersion());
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
            text.append("## Start services\n\n```bash\n./scripts/bootstrap-env.sh\ndocker compose up -d\nset -a && . ./.env && set +a\n./mvnw spring-boot:run\n```\n\n");
            if (c.usesRedis()) text.append("Redis (`redis:6379` inside the Compose network; `127.0.0.1:6379` from the host) is used by distributed rate limiting.\n");
            if (c.database().equals("postgres")) text.append("PostgreSQL (`postgres:5432` inside the network; `127.0.0.1:5432` from the host) uses DATABASE_USERNAME and DATABASE_PASSWORD.\n");
            if (c.database().equals("h2")) text.append("H2 does not run in a container. In-memory data is lost when the application stops.\n");
            text.append("\nThe application runs on the host and uses the published `localhost` ports. Only when the application itself runs inside the Compose network, activate `SPRING_PROFILES_ACTIVE=docker` so `application-docker.yml` uses the service names `redis` and `postgres`.\n");
            text.append("\nA real `.env` file is not versioned. Never commit or share real secrets.\n");
            return text.toString();
        }
        StringBuilder text = new StringBuilder("# Docker — ").append(c.name()).append("\n\n");
        text.append("Ficheiros gerados: `compose.yaml`, `Dockerfile`, `.dockerignore`, `.env.example` e `application-docker.yml`.\n\n");
        text.append("## Arranque\n\n```bash\n./scripts/bootstrap-env.sh\ndocker compose up -d\nset -a && . ./.env && set +a\n./mvnw spring-boot:run\n```\n\n");
        if (c.usesRedis()) text.append("Redis (`redis:6379` no interior da rede; `127.0.0.1:6379` no host) é usado pelo limitador distribuído.\n");
        if (c.database().equals("postgres")) text.append("PostgreSQL (`postgres:5432` na rede; `127.0.0.1:5432` no host) usa as variáveis DATABASE_USERNAME e DATABASE_PASSWORD.\n");
        if (c.database().equals("h2")) text.append("H2 não cria contentor. Os dados em memória desaparecem quando a aplicação para.\n");
        text.append("\nA aplicação corre no host e usa as portas publicadas em `localhost`. Apenas quando a própria aplicação corre dentro da rede do Compose active `SPRING_PROFILES_ACTIVE=docker`, para que `application-docker.yml` use os nomes de serviço `redis` e `postgres`.\n");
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

    static String agentsInstructions(ProjectConfig c) { return ProjectDocumentationTemplates.agentsInstructions(c); }
    static String securityPolicy(ProjectConfig c) { return ProjectDocumentationTemplates.securityPolicy(c); }
    static String securityDocs(ProjectConfig c) { return ProjectDocumentationTemplates.securityDocs(c); }
    static String securityDocsPt(ProjectConfig c, String authenticationSection) {
        return ProjectDocumentationTemplates.securityDocsPt(c, authenticationSection);
    }
    static String securityDocsEn(ProjectConfig c, String authenticationSection) {
        return ProjectDocumentationTemplates.securityDocsEn(c, authenticationSection);
    }
    static String manifest(ProjectConfig c, List<String> deps) { return ProjectDocumentationTemplates.manifest(c, deps); }
    static String generatedHelp(ProjectConfig c) { return ProjectDocumentationTemplates.generatedHelp(c); }
    static String generatedReadme(ProjectConfig c) { return ProjectDocumentationTemplates.generatedReadme(c); }
    static String generatedReadmePt(ProjectConfig c) { return ProjectDocumentationTemplates.generatedReadmePt(c); }
    static String generatedReadmeEn(ProjectConfig c) { return ProjectDocumentationTemplates.generatedReadmeEn(c); }

}
