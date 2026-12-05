## 0.3.0-SNAPSHOT — em desenvolvimento

### Adicionado
- Menus numerados com descrições e escolha por omissão; pergunta redundante de rate limiting removida para perfis predefinidos.
- Modelos de perfis de segurança com storage, fail mode e requisitos de infraestrutura; validador central com estados PASS/WARNING/ERROR/CRITICAL.
- Limitador em memória para development; Redis para standard/strict/custom.
- Docker de primeira classe: Compose, Dockerfile, `.dockerignore`, perfil `docker` e documentação.
- Base de dados H2 (com consola apenas em development) e H2 para testes com PostgreSQL.
- Quatro arquitecturas com templates reais e testes (`layered`, `hexagonal`, `clean`, `modular`).
- Cache de metadados do Initializr, catálogo por `bootVersion` epreenchimento de parâmetros oficiais.
- `jpackage`, instalador/uninstaller Linux e workflow de release multi-OS.
- Investigação de colisão de nome e documentação bilingue.

### Corrigido (encontrado por compilação real de projectos gerados)
- Nome da classe do filtro desactivado e ligação CORS sem argumentos.
- `groupId` derivado de packages de segmento único.
- Variáveis não declaradas nos testes gerados e bean duplicado na arquitectura hexagonal.
- Segredos de teste fictícios para que o contexto Spring arranque sem `.env`.

### Adicionado
- Interface bilingue (português e inglês) com `ResourceBundle`, fallback previsível e testes de paridade de chaves.
- Seleção de idioma no primeiro arranque, persistência por utilizador e comandos `config language` / `config set language`.
- Precedência `--lang` → `JINIT_LANG` → preferência guardada → primeiro arranque.

### Corrigido
- Normalização consistente de entrada (`strip`) antes da validação e da aplicação de valores predefinidos.
- Packages Java de segmento único (ex.: `lumi`) passam a ser aceites, com aviso de estilo a recomendar nomenclatura inversa.
- Validação de packages rejeita segmentos vazios, identificadores inválidos e palavras reservadas com mensagens específicas.
- Artefactos de build (`target/`, `dist/`, `build/`) deixam de ser versionados.

### Adicionado
- JUnit 5 para testes do gerador; `scripts/test.sh` executa build, self-test e testes JUnit.

# Changelog

## 0.2.0-rc1 — 2026-12-05

### Added
- Security profiles: development, standard, strict and custom (rate-limit presets).
- Configurable rate-limit thresholds, window, temporary block and Redis failure mode.
- Configurable BCrypt strength (10–14) for the generated PasswordEncoder bean.
- `jinit verify` alias for structural verification.
- Dynamic Java-version and dependency-ID validation from Spring Initializr v2.3 metadata.
- Extended offline tests and security/architecture documentation.

### Changed
- Redis dependency, application configuration, Compose service and environment settings are now conditional on rate limiting.
- Package names now reject Java keywords and invalid Java identifiers.
- CLI flags, duplicate options, booleans, durations and failure modes are validated strictly before network access in non-interactive mode.
- Generation uses a temporary sibling folder and only publishes the project after verification.

### Security hardening
- Initializr download is streamed and capped at 50 MiB.
- ZIP extraction rejects traversal and enforces entry-count, per-file and total expanded-size limits.
- Generated runtime configuration validates BCrypt and Redis rate-limit ranges.

### Known limitations
- No full identity lifecycle, refresh token family management, MFA, OAuth2/OIDC login or session authentication.
- No hexagonal/clean/modular-monolith generators.
- No post-generation `jinit add ...` or automated dependency scanner.
- Generated Spring application compilation and live Redis/PostgreSQL tests remain unverified in this environment.
