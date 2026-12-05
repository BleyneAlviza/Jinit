# Relatório de testes — jinit 0.3.0-SNAPSHOT

**Data:** 2026-12-05
**Ambiente:** OpenJDK 21.0.12.1, Apache Maven 3.8.7, Docker CLI disponível, jpackage disponível, acesso a `start.spring.io` e Maven Central.

## Executados com sucesso

| Teste | Comando | Resultado |
|---|---|---|
| Build do gerador | `./scripts/build.sh` (javac + JAR + self-test) | PASS |
| Self-test offline | `java -jar dist/jinit.jar self-test` | PASS — 34 verificações |
| Testes unitários do gerador | `mvn -q test` via `scripts/test.sh` | PASS — 58 testes JUnit (10 classes) |
| Validação de packages e normalização | JUnit `InputNormalizerTest`, `JavaPackageValidatorTest` | PASS — 26 casos, incluindo `lumi`, ` lumi  `, `.lumi`, `ao..lumi`, palavras reservadas e Unicode |
| Menus numerados | JUnit `MenuTest` | PASS — selecção numérica, predefinição, entrada inválida, sim/não |
| Localização | JUnit `LocalizationTest`, `UserPreferencesTest` | PASS — paridade PT/EN, fallback, persistência sem segredos |
| Perfis e validação de segurança | JUnit `SecurityProfileTest`, `SecurityConfigValidatorTest` | PASS — 6 casos |
| Docker e H2 | JUnit `GenerationTest` | PASS — 7 casos (serviços, H2, Docker desactivado, rede host/container) |
| Arquitecturas | JUnit `ArchitectureGeneratorTest` | PASS — 4 templates com ficheiros reais |
| Initializr com servidor HTTP local | JUnit `InitializrClientTest` | PASS — 5 casos (metadados, catálogo, download, cache offline, ZIP Slip) |
| Geração real via API oficial | `jinit --lang pt create --non-interactive --name Lumi --package " lumi  " --db postgres --security-profile standard --docker true --output ...` | PASS — projecto criado, Compose com PostgreSQL e Redis, sem pergunta extra de rate limit |
| Geração real hexagonal/clean/modular | `jinit create --non-interactive --architecture <arch> --db h2 --security-profile development` | PASS — 3 projectos gerados |
| Compilação e testes do projecto gerado (layered) | `mvn -f .../Lumi/pom.xml test` | PASS — 6 testes, 0 falhas |
| Compilação e testes dos projectos gerados (hexagonal/clean/modular) | `mvn -f .../pom.xml test` | PASS — 6 testes cada, 0 falhas |
| Instalação global isolada | `HOME=/tmp/... bash scripts/install.sh` + `jinit --version/--help` + `uninstall.sh` | PASS |
| Packaging Linux | `./scripts/package.sh` | PASS — `dist/jinit-0.3.0-SNAPSHOT-linux.tar.gz` gerado com SHA-256 |
| Primeiro arranque de idioma | `XDG_CONFIG_HOME` isolado, resposta `2` via stdin | PASS — preferência `en` guardada; `--lang`/`config set` sobrepostos |

## Bugs reais encontrados por execução e corrigidos

1. `groupId` com `substring(0, lastIndexOf('.'))` falhava para `lumi` (índice -1).
2. Filtro desactivado gerado com nome de classe errado.
3. `SecurityConfig` gerado chamava `corsConfigurationSource()` sem argumentos.
4. Teste estrutural gerado referenciava variáveis `redis` e `architecture` sem declaração.
5. Arquitectura hexagonal gerava dois beans `HealthQuery`.
6. Contexto Spring de testes falhava por segredos JWT ausentes — passou a existir configuração de teste fictícia.

## Não executados

| Teste | Motivo |
|---|---|
| Integração real com Redis/PostgreSQL em contentores | Não iniciámos `docker compose up`; a geração e os testes não dependem destes serviços |
| `.deb` | `jpackage --type deb` não produziu pacote neste ambiente; tarball é o artefacto válido |
| Instaladores Windows/macOS | Requerem runners nativos; apenas workflow de CI preparado |
| DAST/SAST/pentest e avaliação ASVS completa | Fora do âmbito desta execução |
| Busca oficial de marcas (IAPI/WIPO/EUIPO/USPTO) com resultados interpretáveis | Portais exigem fluxo interactivo; ver `docs/NAME_COLLISION_RESEARCH.md` |

## Como reproduzir

```bash
./scripts/test.sh
./jinit self-test
./scripts/package.sh
```
