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
        boolean springSectionStarted = false;
        if (c.database().equals("postgres")) {
            yaml.append("spring:\n  datasource:\n    url: ${DATABASE_URL:jdbc:postgresql://postgres:5432/app_db}\n");
            springSectionStarted = true;
        } else if (c.database().equals("mysql")) {
            yaml.append("spring:\n  datasource:\n    url: ${DATABASE_URL:jdbc:mysql://mysql:3306/app_db}\n");
            springSectionStarted = true;
        }
        if (c.usesRedis()) {
            if (!springSectionStarted) yaml.append("spring:\n");
            yaml.append("  data:\n    redis:\n      host: ${REDIS_HOST:redis}\n      port: ${REDIS_PORT:6379}\n      password: ${REDIS_PASSWORD:}\n");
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
            text.append("## Start services\n\nLinux/macOS:\n```bash\n./scripts/bootstrap-env.sh\ndocker compose up -d\nset -a && . ./.env && set +a\n./mvnw spring-boot:run\n```\n\nWindows PowerShell:\n```powershell\n.\\scripts\\bootstrap-env.ps1\njinit start .\n```\n\n");
            if (c.usesRedis()) text.append("Redis (`redis:6379` inside the Compose network; `127.0.0.1:6379` from the host) is used by distributed rate limiting.\n");
            if (c.database().equals("postgres")) text.append("PostgreSQL (`postgres:5432` inside the network; `127.0.0.1:5432` from the host) uses DATABASE_USERNAME and DATABASE_PASSWORD.\n");
            if (c.database().equals("mysql")) text.append("MySQL (`mysql:3306` inside the network; `127.0.0.1:3306` from the host) uses DATABASE_USERNAME and DATABASE_PASSWORD.\n");
            if (c.database().equals("h2")) text.append("H2 does not run in a container. In-memory data is lost when the application stops.\n");
            text.append("\nThe application runs on the host and uses the published `localhost` ports. Only when the application itself runs inside the Compose network, activate `SPRING_PROFILES_ACTIVE=docker` so `application-docker.yml` uses the Compose service names for the selected database and Redis.\n");
            text.append("\nA real `.env` file is not versioned. Never commit or share real secrets.\n");
            return text.toString();
        }
        StringBuilder text = new StringBuilder("# Docker — ").append(c.name()).append("\n\n");
        text.append("Ficheiros gerados: `compose.yaml`, `Dockerfile`, `.dockerignore`, `.env.example` e `application-docker.yml`.\n\n");
        text.append("## Arranque\n\nLinux/macOS:\n```bash\n./scripts/bootstrap-env.sh\ndocker compose up -d\nset -a && . ./.env && set +a\n./mvnw spring-boot:run\n```\n\nWindows PowerShell:\n```powershell\n.\\scripts\\bootstrap-env.ps1\njinit start .\n```\n\n");
        if (c.usesRedis()) text.append("Redis (`redis:6379` no interior da rede; `127.0.0.1:6379` no host) é usado pelo limitador distribuído.\n");
        if (c.database().equals("postgres")) text.append("PostgreSQL (`postgres:5432` na rede; `127.0.0.1:5432` no host) usa as variáveis DATABASE_USERNAME e DATABASE_PASSWORD.\n");
        if (c.database().equals("mysql")) text.append("MySQL (`mysql:3306` na rede; `127.0.0.1:3306` no host) usa as variáveis DATABASE_USERNAME e DATABASE_PASSWORD.\n");
        if (c.database().equals("h2")) text.append("H2 não cria contentor. Os dados em memória desaparecem quando a aplicação para.\n");
        text.append("\nA aplicação corre no host e usa as portas publicadas em `localhost`. Apenas quando a própria aplicação corre dentro da rede do Compose active `SPRING_PROFILES_ACTIVE=docker`, para que `application-docker.yml` use os nomes de serviço Compose da base de dados seleccionada e do Redis.\n");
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
            case "mysql" -> "  datasource:\n" +
                    "    url: ${DATABASE_URL:jdbc:mysql://localhost:3306/app_db}\n" +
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


    /** Flat configuration used when Docker is disabled. */
    static String applicationProperties(ProjectConfig c) {
        StringBuilder out = new StringBuilder();
        out.append("server.port=${PORT:8080}\n")
           .append("server.max-http-request-header-size=8KB\n")
           .append("server.shutdown=graceful\n")
           .append("server.error.include-message=never\n")
           .append("server.error.include-binding-errors=never\n")
           .append("server.error.include-stacktrace=never\n")
           .append("server.error.include-exception=false\n")
           .append("spring.main.web-application-type=servlet\n")
           .append("spring.application.name=").append(c.name()).append("\n")
           .append("spring.jackson.deserialization.fail-on-unknown-properties=true\n")
           .append("spring.lifecycle.timeout-per-shutdown-phase=20s\n")
           .append("management.endpoints.web.exposure.include=health,info\n")
           .append("management.endpoint.health.show-details=never\n")
           .append("management.info.env.enabled=false\n");
        switch (c.database()) {
            case "postgres", "mysql" -> {
                String url = c.database().equals("mysql")
                        ? "jdbc:mysql://localhost:3306/app_db" : "jdbc:postgresql://localhost:5432/app_db";
                out.append("spring.datasource.url=${DATABASE_URL:").append(url).append("}\n")
                   .append("spring.datasource.username=${DATABASE_USERNAME:app}\n")
                   .append("spring.datasource.password=${DATABASE_PASSWORD:}\n")
                   .append("spring.jpa.open-in-view=false\n")
                   .append("spring.jpa.hibernate.ddl-auto=").append(c.authenticationEnabled() ? "update" : "validate").append("\n")
                   .append("spring.jpa.properties.hibernate.jdbc.time_zone=UTC\n");
            }
            case "h2" -> out.append("spring.datasource.url=${DATABASE_URL:jdbc:h2:mem:app_db;DB_CLOSE_DELAY=-1}\n")
                    .append("spring.datasource.username=${DATABASE_USERNAME:sa}\n")
                    .append("spring.datasource.password=${DATABASE_PASSWORD:}\n")
                    .append("spring.jpa.open-in-view=false\n")
                    .append("spring.jpa.hibernate.ddl-auto=update\n")
                    .append("spring.h2.console.enabled=false\n")
                    .append("spring.h2.console.settings.web-allow-others=false\n");
            default -> { }
        }
        if (c.usesRedis()) out.append("spring.data.redis.host=${REDIS_HOST:localhost}\n")
                .append("spring.data.redis.port=${REDIS_PORT:6379}\n")
                .append("spring.data.redis.password=${REDIS_PASSWORD:}\n")
                .append("spring.data.redis.timeout=2s\n");
        out.append("jinit.security.profile=").append(c.securityProfile()).append("\n")
           .append("jinit.security.rate-limit-storage=").append(c.usesRedis() ? "redis" : c.usesInMemoryRateLimit() ? "memory" : "none").append("\n")
           .append("jinit.security.authentication.enabled=").append(c.authenticationEnabled()).append("\n")
           .append("jinit.security.authentication.strategy=").append(c.authentication().toUpperCase(java.util.Locale.ROOT)).append("\n")
           .append("jinit.security.authentication.identifier=").append(c.loginIdentifier()).append("\n")
           .append("jinit.security.authentication.public-registration=").append(c.publicRegistration()).append("\n")
           .append("jinit.security.authentication.rehash-on-success=").append(c.rehashOnSuccess()).append("\n")
           .append("jinit.security.tokens.access-expiration=${JWT_ACCESS_TTL:").append(c.accessTokenTtl()).append("}\n")
           .append("jinit.security.tokens.refresh-expiration=").append(c.refreshTokenTtl()).append("\n")
           .append("jinit.security.tokens.refresh-rotation=true\n")
           .append("jinit.security.tokens.reuse-detection=true\n")
           .append("jinit.security.bootstrap-admin.enabled=${BOOTSTRAP_ADMIN_ENABLED:false}\n")
           .append("jinit.security.bootstrap-admin.username=${BOOTSTRAP_ADMIN_USERNAME:}\n")
           .append("jinit.security.bootstrap-admin.email=${BOOTSTRAP_ADMIN_EMAIL:}\n")
           .append("jinit.security.bootstrap-admin.password=${BOOTSTRAP_ADMIN_PASSWORD:}\n")
           .append("security.passwords.bcrypt-strength=${BCRYPT_STRENGTH:").append(c.bcryptStrength()).append("}\n")
           .append("security.jwt.issuer=${JWT_ISSUER:https://local.invalid/").append(c.name()).append("}\n")
           .append("security.jwt.audience=${JWT_AUDIENCE:").append(c.name()).append("}\n")
           .append("security.jwt.current-kid=${JWT_CURRENT_KID:v1}\n")
           .append("security.jwt.current-secret=${JWT_CURRENT_SECRET:}\n")
           .append("security.jwt.previous-kid=${JWT_PREVIOUS_KID:}\n")
           .append("security.jwt.previous-secret=${JWT_PREVIOUS_SECRET:}\n")
           .append("security.jwt.access-token-ttl=${JWT_ACCESS_TTL:").append(c.accessTokenTtl()).append("}\n")
           .append("security.cors.allowed-origins=${CORS_ALLOWED_ORIGINS:http://localhost:3000,http://localhost:5173}\n")
           .append("security.rate-limit.enabled=${RATE_LIMIT_ENABLED:").append(c.rateLimit()).append("}\n")
           .append("security.rate-limit.max-requests=${RATE_LIMIT_MAX_REQUESTS:").append(c.rateLimitMaxRequests()).append("}\n")
           .append("security.rate-limit.window=${RATE_LIMIT_WINDOW:").append(c.rateLimitWindow()).append("}\n")
           .append("security.rate-limit.ban-duration=${RATE_LIMIT_BAN_DURATION:").append(c.rateLimitBanDuration()).append("}\n")
           .append("security.rate-limit.fail-open=${RATE_LIMIT_FAIL_OPEN:").append(c.rateLimitFailOpen()).append("}\n");
        return out.toString();
    }

    static String applicationDevProperties(ProjectConfig c) {
        return "# Development only. Activate with SPRING_PROFILES_ACTIVE=development.\n"
                + "spring.h2.console.enabled=true\n"
                + "spring.h2.console.path=/h2-console\n"
                + "spring.h2.console.settings.web-allow-others=false\n"
                + "jinit.security.profile=development\n";
    }

    static String envExample(ProjectConfig c) {
        boolean english = c.projectLanguage().equalsIgnoreCase("en");
        String header = english
                ? "# Copy to .env with: ./scripts/bootstrap-env.sh (Linux/macOS) or .\\scripts\\bootstrap-env.ps1 (Windows)"
                : "# Copia para .env com: ./scripts/bootstrap-env.sh (Linux/macOS) ou .\\scripts\\bootstrap-env.ps1 (Windows)";
        String redis = c.usesRedis() ? (c.docker()
                ? "REDIS_HOST=localhost\nREDIS_PORT=6379\nREDIS_PASSWORD=GERADO_PELO_SCRIPT\n"
                : "REDIS_HOST=localhost\nREDIS_PORT=6379\nREDIS_PASSWORD=\n") : "";
        String database = List.of("postgres", "mysql").contains(c.database())
                ? "DATABASE_USERNAME=app\nDATABASE_PASSWORD=GERADO_PELO_SCRIPT\n"
                  + (c.database().equals("mysql") && c.docker() ? "MYSQL_ROOT_PASSWORD=GERADO_PELO_SCRIPT\n" : "")
                : "";
        String webhook = c.selectedModules().contains("webhooks")
                ? (english ? "# Configure the provider webhook signing secret.\n" : "# Configura o segredo de assinatura do webhook do fornecedor.\n")
                  + "JINIT_WEBHOOK_SECRET=\n"
                : "";
        String payments = c.selectedModules().contains("payments")
                ? "# Payment provider is disabled by default. Enable only after merchant onboarding.\\n"
                  + "JINIT_PAYMENTS_PROVIDER=unconfigured\\n"
                  + "# AppyPay sandbox defaults; obtain credentials and an approved GPO method from AppyPay.\\n"
                  + "JINIT_APPYPAY_AUTH_URL=https://login.microsoftonline.com/appypaydev.onmicrosoft.com/oauth2/token\\n"
                  + "JINIT_APPYPAY_API_BASE_URL=https://gwy-api-tst.appypay.co.ao/v2.0\\n"
                  + "JINIT_APPYPAY_CLIENT_ID=\\n"
                  + "JINIT_APPYPAY_CLIENT_SECRET=\\n"
                  + "JINIT_APPYPAY_RESOURCE=2aed7612-de64-46b5-9e59-1f48f8902d14\\n"
                  + "JINIT_APPYPAY_PAYMENT_METHOD=\\n"
                : "";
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
                %s%s%s
                """.formatted(header, c.name(), redis, c.bcryptStrength(), c.rateLimit(), c.rateLimitMaxRequests(),
                c.rateLimitWindow(), c.rateLimitBanDuration(), c.rateLimitFailOpen(), c.name(), c.name(),
                c.accessTokenTtl(), database, webhook, bootstrap) + payments;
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
        String mysql = c.database().equals("mysql") && c.docker() ? """
                  mysql:
                    image: mysql:8.4
                    container_name: ${COMPOSE_PROJECT_NAME:-jinit}-mysql
                    restart: unless-stopped
                    environment:
                      MYSQL_DATABASE: app_db
                      MYSQL_USER: ${DATABASE_USERNAME:-app}
                      MYSQL_PASSWORD: ${DATABASE_PASSWORD:?Run scripts/bootstrap-env.sh first}
                      MYSQL_ROOT_PASSWORD: ${MYSQL_ROOT_PASSWORD:?Run scripts/bootstrap-env.sh first}
                    ports:
                      - "127.0.0.1:3306:3306"
                    volumes:
                      - mysql_data:/var/lib/mysql
                    healthcheck:
                      test: ["CMD-SHELL", "mysqladmin ping -h 127.0.0.1 -uroot -p$${MYSQL_ROOT_PASSWORD} --silent"]
                      interval: 10s
                      timeout: 5s
                      retries: 10
                      start_period: 30s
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
        String services = redis.isEmpty() && postgres.isEmpty() && mysql.isEmpty() ? "services: {}\n" : "services:\n" + redis + postgres + mysql;
        List<String> volumeNames = new ArrayList<>();
        if (c.usesRedis()) volumeNames.add("  redis_data:");
        if (c.database().equals("postgres")) volumeNames.add("  postgres_data:");
        if (c.database().equals("mysql")) volumeNames.add("  mysql_data:");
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
        String dbSecret = List.of("postgres", "mysql").contains(c.database())
                ? "            db_password=\"$(openssl rand -hex 24)\"\n            sed -i \"s|DATABASE_PASSWORD=GERADO_PELO_SCRIPT|DATABASE_PASSWORD=${db_password}|\" .env\n"
                : "";
        String mysqlRootSecret = c.database().equals("mysql") && c.docker()
                ? "            mysql_root_password=\"$(openssl rand -hex 32)\"\n            sed -i \"s|MYSQL_ROOT_PASSWORD=GERADO_PELO_SCRIPT|MYSQL_ROOT_PASSWORD=${mysql_root_password}|\" .env\n"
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
                %s%s%s            chmod 600 .env
                echo "%s"
                """.formatted(existing, missingExample, openssl, redisSecret, dbSecret, mysqlRootSecret, created);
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


    /** Windows equivalent of bootstrap-env.sh. Uses cryptographic random bytes and a user-only ACL. */
    static String bootstrapEnvPs1(ProjectConfig c) { return """
            $ErrorActionPreference = "Stop"
            Set-Location (Split-Path -Parent $PSScriptRoot)
            $envFile = Join-Path (Get-Location) ".env"
            function Protect-EnvFile([string]$path) {
                $identity = [Security.Principal.WindowsIdentity]::GetCurrent().Name
                & icacls.exe $path /inheritance:r /grant:r "$($identity):(F)" | Out-Null
                if ($LASTEXITCODE -ne 0) { throw "Could not restrict .env permissions to the current user." }
            }
            if (Test-Path $envFile) {
                Protect-EnvFile $envFile
                Write-Host ".env already exists; existing secrets were preserved."
                exit 0
            }
            $example = Join-Path (Get-Location) ".env.example"
            if (-not (Test-Path $example)) { throw "Missing .env.example." }
            $content = Get-Content $example -Raw
            function New-Secret([int]$length) {
                $bytes = New-Object byte[] $length
                $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
                try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
                return [Convert]::ToBase64String($bytes)
            }
            $jwtSecret = New-Secret 64
            $content = [regex]::Replace($content, '(?m)^JWT_CURRENT_SECRET=.*$', "JWT_CURRENT_SECRET=$jwtSecret")
            foreach ($entry in @(
                @{ Key = "REDIS_PASSWORD"; Bytes = 24 },
                @{ Key = "DATABASE_PASSWORD"; Bytes = 24 },
                @{ Key = "MYSQL_ROOT_PASSWORD"; Bytes = 32 }
            )) {
                $pattern = "(?m)^" + [regex]::Escape($entry.Key) + "=GERADO_PELO_SCRIPT$"
                if ($content -match $pattern) {
                    $secret = New-Secret $entry.Bytes
                    $content = [regex]::Replace($content, $pattern, ($entry.Key + "=" + $secret))
                }
            }
            Set-Content -Path $envFile -Value $content -Encoding ascii
            Protect-EnvFile $envFile
            Write-Host ".env created with restricted permissions. Never commit or share it."
            """; }

    /** Windows equivalent of rotate-jwt-keys.sh; raw secrets are never printed. */
    static String rotateKeysPs1(ProjectConfig c) { return """
            $ErrorActionPreference = "Stop"
            Set-Location (Split-Path -Parent $PSScriptRoot)
            $envFile = Join-Path (Get-Location) ".env"
            if (-not (Test-Path $envFile)) { throw "Missing .env. Run scripts/bootstrap-env.ps1 first." }
            $content = Get-Content $envFile -Raw
            $oldSecret = [regex]::Match($content, '(?m)^JWT_CURRENT_SECRET=(.*)$').Groups[1].Value
            $oldKid = [regex]::Match($content, '(?m)^JWT_CURRENT_KID=(.*)$').Groups[1].Value
            if ([string]::IsNullOrWhiteSpace($oldSecret)) { throw "JWT_CURRENT_SECRET is empty." }
            $bytes = New-Object byte[] 64
            $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
            try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
            $newSecret = [Convert]::ToBase64String($bytes)
            $newKid = "k" + ([guid]::NewGuid().ToString("N").Substring(0,16))
            $content = [regex]::Replace($content, '(?m)^JWT_PREVIOUS_SECRET=.*$', "JWT_PREVIOUS_SECRET=$oldSecret")
            $content = [regex]::Replace($content, '(?m)^JWT_PREVIOUS_KID=.*$', "JWT_PREVIOUS_KID=$oldKid")
            $content = [regex]::Replace($content, '(?m)^JWT_CURRENT_SECRET=.*$', "JWT_CURRENT_SECRET=$newSecret")
            $content = [regex]::Replace($content, '(?m)^JWT_CURRENT_KID=.*$', "JWT_CURRENT_KID=$newKid")
            Set-Content -Path $envFile -Value $content -Encoding ascii
            $identity = [Security.Principal.WindowsIdentity]::GetCurrent().Name
            & icacls.exe $envFile /inheritance:r /grant:r "$($identity):(F)" | Out-Null
            if ($LASTEXITCODE -ne 0) { throw "Could not restrict .env permissions." }
            Write-Host "JWT signing key rotated. Keep the previous key until tokens signed by it have expired."
            """; }

    /** Creates a source archive without local secrets on Windows. */
    static String packageProjectPs1(ProjectConfig c) { return """
            $ErrorActionPreference = "Stop"
            $root = Split-Path -Parent $PSScriptRoot
            Set-Location $root
            $name = Split-Path -Leaf $root
            $parent = Split-Path -Parent $root
            $archive = Join-Path $parent "$name-source.zip"
            if (Test-Path $archive) { Remove-Item $archive -Force }
            $excluded = @(".git", "target", "build", "dist", ".idea", ".vscode", "node_modules")
            $items = Get-ChildItem -Force | Where-Object {
                $name = $_.Name
                $isSecretEnv = $name -eq ".env" -or ($name.StartsWith(".env.") -and $name -ne ".env.example")
                -not $isSecretEnv -and $name -notin $excluded
            } | ForEach-Object { $_.FullName }
            if (-not $items) { throw "No project files found to package." }
            Compress-Archive -Path $items -DestinationPath $archive -CompressionLevel Optimal
            Get-FileHash -Path $archive -Algorithm SHA256
            Write-Host "Shareable archive created without .env: $archive"
            """; }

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
