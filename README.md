# jinit — Inicializador seguro de projectos Spring Boot

**Versão 0.3.0-SNAPSHOT** — CLI Java que usa a API oficial do Spring Initializr e aplica uma baseline de arquitectura, segurança, base de dados e Docker.

Princípio: **Seguro por omissão. Configurável por desenho. Fácil de entender. Mantido continuamente.**

## Estado real

| Capacidade | Estado |
|---|---|
| Spring Initializr (metadados + `starter.zip`) | Implementado com cache e validação dinâmica |
| Idiomas | Português e inglês, com preferência persistida |
| Menus numerados | Implementados, com descrições e predefinições |
| Arquitecturas | `layered`, `hexagonal`, `clean`, `modular` com templates e testes |
| Perfis de segurança | `development`, `standard`, `strict`, `custom` com predefinições coerentes |
| Limitação de taxa | Redis (standard/strict/custom) ou em memória (development) |
| Bases de dados | PostgreSQL, H2 e nenhuma |
| Docker | Compose, Dockerfile, `.dockerignore`, `.env.example`, perfil `docker` |
| Verificação | `jinit doctor` / `jinit verify` com diagnóstico de ambiente |
| Instalação Linux | `~/.local/bin`, `jpackage` e `.tar.gz` |
| Login, registo, MFA, refresh tokens, sessões, OAuth2/OIDC | **Não implementados** — não apresentados como opção |
| `jinit add ...` / `jinit update` | **Não implementados** |
| Windows/macOS installers | Não construídos neste ambiente; workflow de CI preparado |

## Requisitos

JDK 21+, internet para `start.spring.io` e Maven Central. Docker/Redis/PostgreSQL apenas em tempo de execução, nunca necessários para gerar o projecto.

## Instalar

```bash
./scripts/build.sh
./scripts/install.sh
export PATH="$HOME/.local/bin:$PATH"
jinit --version
```

Desinstalar: `./scripts/uninstall.sh`. Detalhes em `docs/INSTALLATION.md`.

## Usar

```bash
jinit --lang pt create
jinit --lang en create
jinit config set language en
jinit create --non-interactive --name Lumi --package " lumi  " \
  --db postgres --security-profile standard --docker true --output .
jinit doctor .
jinit self-test
```

O assistente pede idioma (só no primeiro arranque), nome, package, versão Java, arquitectura, base de dados, perfil de segurança e Docker. Perguntas avançadas de limitação de taxa e BCrypt só aparecem em `custom`.

## Compilar e testar

```bash
./scripts/test.sh          # build + self-test + JUnit
./scripts/package.sh       # imagem jpackage + tarball + SHA-256
```

## Documentação

- `docs/CLI_GUIDE.md`, `docs/I18N.md`
- `docs/SECURITY_PROFILES.md`, `docs/SECURITY_CONFIGURATION.md`
- `docs/DOCKER_GUIDE.md`, `docs/DATABASE_GUIDE.md`, `docs/INITIALIZR_API.md`
- `docs/ARCHITECTURE.md`, `docs/AUDIT_REPORT.md`, `docs/TEST_REPORT.md`
- `docs/NAME_COLLISION_RESEARCH.md` (sem autorização legal)

## Licença

MIT. O projecto gerado fica sujeito às licenças das suas dependências.
