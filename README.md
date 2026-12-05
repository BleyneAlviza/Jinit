# jinit — Secure Spring Boot Project Initializer

**Versão 0.2.0-rc1** — CLI Java para gerar um projecto Spring Boot através do Spring Initializr e aplicar uma baseline de arquitectura, segurança e documentação.

Princípio do produto: **Secure by Default. Configurable by Design. Continuously Maintained.**

O `jinit` não promete aplicações invulneráveis. Esta versão melhora a geração e a configuração do baseline existente, valida combinações conhecidas e documenta o que ainda não está implementado.

## Estado real desta versão

| Capacidade | Estado |
|---|---|
| Spring Initializr + Maven | Implementado; requer internet |
| Versão Java | Lida dos metadados actuais do Initializr; o CLI rejeita versões indisponíveis |
| Layered architecture | Implementada |
| Hexagonal / Clean / Modular Monolith | Não implementadas |
| JWT bearer HS512 | Implementado como resource server e serviço de emissão |
| Login, registo, recuperação, MFA e refresh tokens | Não implementados |
| BCrypt | Bean configurável; ainda não ligado a um fluxo de identidade |
| Rate limiting Redis por IP | Implementado com janela fixa e script Lua atómico |
| Perfis development / standard / strict / custom | Implementados como predefinições de rate limit, não como políticas completas de segurança |
| Alteração pós-geração por `jinit add ...` | Não implementada; editar configuração gerada e executar `jinit verify` |
| Validação estrutural do projecto | Implementada; não substitui testes, SAST, DAST ou revisão de segurança |

Consulte `docs/AUDIT_REPORT.md` e `docs/OWASP-COVERAGE.md` para conhecer o alcance exacto.

## Requisitos

- JDK 21 ou superior para executar e compilar o próprio `jinit`.
- Internet para obter o projecto em `https://start.spring.io`.
- Maven Wrapper e acesso ao Maven Central para compilar a aplicação gerada.
- Docker Compose e Redis quando o rate limiting estiver activo; PostgreSQL quando essa base de dados for seleccionada.

O próprio CLI não utiliza bibliotecas externas: é compilado com `javac` e a biblioteca standard do Java 21. Antes de descarregar o projecto, consulta os metadados HAL/JSON do Spring Initializr para confirmar a versão Java e cada ID de dependência solicitada.

## Compilar e executar

```bash
./scripts/build.sh
./jinit --help
./jinit --version
./jinit self-test
```

O `self-test` executa verificações locais sem internet.

Instalar o comando no Ubuntu:

```bash
./scripts/install.sh
export PATH="$HOME/.local/bin:$PATH"
jinit --help
```

## Criar um projecto

Assistente interactivo:

```bash
./jinit create
```

Exemplo não-interactivo:

```bash
./jinit create \
  --non-interactive \
  --name catalog-api \
  --package ao.tech360.catalog \
  --java 21 \
  --architecture layered \
  --db postgres \
  --security-profile standard \
  --rate-limit true \
  --rate-limit-max 120 \
  --rate-limit-window 1m \
  --rate-limit-ban-duration 15m \
  --rate-limit-fail-mode fail-closed \
  --bcrypt-strength 12 \
  --output .
```

Sem PostgreSQL e sem Redis:

```bash
./jinit create --non-interactive \
  --name demo-api --package ao.demo.api --db none \
  --rate-limit false --output .
```

O projecto é montado numa pasta temporária no mesmo directório e só é movido para o destino depois da extracção e validação estrutural. Pastas finais não vazias nunca são substituídas.

## Opções de segurança

Perfis disponíveis:

| Perfil | Limite por janela | Janela | Bloqueio |
|---|---:|---:|---:|
| `development` | 300 | 1 minuto | 5 minutos |
| `standard` | 120 | 1 minuto | 15 minutos |
| `strict` | 60 | 1 minuto | 30 minutos |
| `custom` | Começa nos valores standard; permite substituição por flags | Configurável | Configurável |

Os perfis desta versão ajustam apenas os valores predefinidos do rate limiting. Não mudam o mecanismo de autenticação nem representam políticas ASVS completas.

Flags adicionais:

- `--rate-limit true|false`
- `--rate-limit-max N` (1 a 1.000.000)
- `--rate-limit-window 30s|1m|PT1M` (1 ms a 1 dia)
- `--rate-limit-ban-duration 5m|15m` (1 ms a 30 dias)
- `--rate-limit-fail-mode fail-closed|fail-open`
- `--bcrypt-strength 10..14`

O perfil `strict` não permite `fail-open` quando o Redis está activo. O CLI rejeita flags desconhecidas, opções duplicadas e valores booleanos/durações inválidos.

Quando `--rate-limit false`, o `jinit` omite a dependência Spring Data Redis, a configuração Redis, o serviço Redis no Compose e as respectivas variáveis de ambiente. O Redis não é necessário apenas para executar o baseline sem rate limiting.

## Arrancar a aplicação gerada

```bash
cd catalog-api
./scripts/bootstrap-env.sh
# Ajusta CORS_ALLOWED_ORIGINS no .env ao frontend real.
docker compose up -d
set -a && . ./.env && set +a
./mvnw verify
./mvnw spring-boot:run
```

Se seleccionaste `--db none` e `--rate-limit false`, não há serviços Docker necessários para o baseline.

Testes manuais iniciais:

```bash
curl -i http://localhost:8080/api/public/ping
curl -i http://localhost:8080/api/private/ping
```

O segundo endpoint deve responder `401` sem um bearer token válido. O starter inclui `JwtTokenService`, mas não cria rota de login nem utilizadores fictícios: a emissão de tokens só deve ser ligada depois de autenticar credenciais reais.

## Comandos

| Comando | Função |
|---|---|
| `jinit create` | Cria um projecto via Spring Initializr e aplica a baseline |
| `jinit doctor [pasta]` | Verifica a estrutura e a coerência básica de um projecto gerado |
| `jinit verify [pasta]` | Alias de `doctor` |
| `jinit self-test` | Executa testes locais do gerador sem internet |
| `jinit --version` | Mostra a versão |

`doctor`/`verify` verificam ficheiros esperados e a coerência básica das escolhas de Redis. Não analisam regras de negócio, não executam a aplicação e não substituem uma auditoria de segurança.

## Referências oficiais

- [Spring Initializr Reference Guide — metadata API](https://docs.spring.io/initializr/docs/current/reference/html/)
- [Spring Boot System Requirements](https://docs.spring.io/spring-boot/system-requirements.html)

## Segurança presente no starter

- Spring Security stateless com validação de JWT HS512.
- Rotação de chave JWT com `kid`, chave activa e anterior.
- Validação de issuer, audience, subject, assinatura e tempos `iat`, `nbf`, `exp`.
- Rate limiting Redis com script Lua atómico e bloqueio temporário por IP, quando seleccionado.
- Fail-closed por padrão quando Redis falha; fail-open apenas por opção explícita.
- CORS com allowlist configurável.
- CSP, HSTS, X-Content-Type-Options, X-Frame-Options, Referrer-Policy e Permissions-Policy.
- Bean `PasswordEncoder` BCrypt com strength configurável e validado entre 10 e 14.
- Segredos gerados localmente, `.env` ignorado pelo Git e permissões `600` no bootstrap.
- Respostas de erro sem stack trace nem detalhes internos.
- Testes de regressão gerados para rotação JWT e estrutura crítica.

**Limitação importante:** o bean BCrypt ainda não está ligado a um fluxo de registo/login porque gestão de utilizadores não faz parte desta versão. Não interpretes a presença do bean como sistema de autenticação por password completo.

## Limitações e próximos passos

- Apenas arquitectura layered, Maven e Spring Boot.
- Apenas JWT bearer HS512; OAuth2/OIDC como provedor de identidade, sessões e autenticação híbrida não são opções do gerador nesta versão.
- Sem login, registo, recuperação de conta, MFA, refresh tokens, detecção de reutilização ou revogação de família de refresh tokens.
- Rate limiting inicial é por IP e janela fixa; ainda não é por utilizador, rota ou plano.
- IP utiliza `request.getRemoteAddr()` e ignora `X-Forwarded-For`; proxies confiáveis requerem configuração explícita futura.
- Não existe ainda `jinit add security`, `jinit add authentication`, `jinit update` nem migração segura de módulos pós-geração.
- `doctor` verifica estrutura e consistência, mas não executa scanner de dependências, SAST, DAST ou pentest.
- XSS depende também do frontend e do contexto de renderização. CSP não substitui encoding contextual.
- SQL injection é mitigada por queries parametrizadas/JPA; qualquer SQL nativo deve ser revisto.
- Não foi possível executar a geração real via Spring Initializr nem o Maven do starter nesta construção: o ambiente não tem Maven instalado nem foi validada a ligação externa. Ver `docs/TEST_REPORT.md`.

## Estrutura do gerador

```text
jinit-mvp/
├── dist/jinit.jar
├── src/main/java/io/jinit/JInit.java
├── scripts/
│   ├── build.sh
│   └── install.sh
├── docs/
└── jinit
```

O gerador continua concentrado numa classe Java e em templates textuais. A separação em módulos é um trabalho estrutural recomendado para a próxima versão.

## Licença

MIT. O projecto gerado continua sujeito às licenças das suas dependências Spring e de terceiros.
