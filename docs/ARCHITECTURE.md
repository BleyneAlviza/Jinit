# Arquitectura — jinit

## Estrutura do gerador

O gerador é uma aplicação Java 21 com a biblioteca padrão; apenas os testes usam JUnit 5 (via Maven).

- `io.jinit.JInit` — ponto de entrada e orquestração da geração.
- `io.jinit.Brand` — nome, comando e versão centralizados.
- `io.jinit.cli` — `Console` e `Menu` numerados, independentes da lógica de negócio.
- `io.jinit.i18n` — `Language`, `Messages` (ResourceBundle), `UserPreferences`.
- `io.jinit.domain` — `ProjectConfig`, `ArchitectureOption`, `DatabaseOption`, `SecurityProfile`.
- `io.jinit.validation` — normalização, validação de packages Java e validação de configuração de segurança.
- `io.jinit.infrastructure.initializr` — cliente oficial com cache, limites e extracção segura.
- `io.jinit.generator` — templates de arquitectura.
- `io.jinit.diagnostics` — `doctor` de ambiente e projecto.

## Fluxo de geração

1. Resolver idioma (antes de qualquer rede).
2. Parsear opções; validar combinações localmente em modo não-interactivo.
3. Consultar metadados oficiais (com cache) e catálogo de dependências para a versão Boot.
4. Resolver configuração interactiva (menus) ou por argumentos.
5. Validar packages, arquitectura, base de dados e segurança.
6. Descarregar ZIP, extrair com limites em directório temporário.
7. Aplicar baseline e templates da arquitectura escolhida.
8. Verificar estrutura e publicar com `ATOMIC_MOVE`.

## Arquitecturas geradas

- **Layered:** `modules/system` (controllers, serviço, porta), `common`, `config/security`.
- **Hexagonal:** `domain/model`, `application/port/{in,out}`, `application/service`, `infrastructure/adapter/{in,out}`, `configuration`.
- **Clean:** `domain`, `application/usecase`, `application/service`, `infrastructure/persistence`, `presentation`.
- **Modular Monolith:** `modules/{users,authentication,notifications,payments}`, `shared`.

MVC é um padrão de apresentação, não uma alternativa a estas arquitecturas.

## Segurança gerada

Spring Security stateless, JWT HS512 com rotação de chaves e validação de claims, CORS por allowlist, headers, filtro de limitação (Redis ou memória), erros Problem Details e segredos fora do repositório.

## Não implementado

Login/registo/MFA/refresh tokens, sessões, OAuth2/OIDC client, `jinit add ...`, `jinit update`, SAST/DAST e autorização específica de domínio.
