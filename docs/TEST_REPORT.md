# Relatório de testes — JInit 0.5.2-SNAPSHOT

Este relatório apresenta primeiro a validação remota de 0.5.2, preserva a execução de CI de 0.5.1 como histórico e separa os testes locais de aplicações geradas em 0.5.0. Resultados não executados continuam identificados como tal.

## CI remota — versão 0.5.2-SNAPSHOT

- Workflow: GitHub Actions, execução [#61](https://github.com/BleyneAlviza/Jinit/actions/runs/48142213631).
- Commit validado: `b64df172546240ac894dc40c2e4d1e0d4f2f33d9`.
- Matriz: Eclipse Temurin JDK 21.0.13 e JDK 25.0.5.
- Em cada ambiente, `mvn --batch-mode --no-transfer-progress clean verify`: **104 testes, 0 falhas, 0 erros, 0 ignorados**; BUILD SUCCESS.
- Em cada ambiente, `bash scripts/build.sh`: build standalone com `javac --release 21` concluído e **63 verificações offline passaram**.
- Em cada ambiente, `bash scripts/package.sh`: criação do tarball Linux com runtime incluído e do ZIP de código-fonte; extracção de ambos e verificação do launcher, permissões e ausência de `.env` concluídas.
- Resultado: **SUCCESS nos dois jobs da matriz**, incluindo empacotamento.

A execução confirma que o JInit compilado para Java 21 executa e passa a sua suite em runtimes Java 21 e 25. Os novos testes de `Doctor` cobrem JDK 17 com projecto Java 17, compilador inferior ao alvo e ausência de `javac`.

A mesma execução também construiu os pacotes de distribuição Linux e código-fonte em ambos os JDKs. O tarball Linux foi extraído e o launcher incluído respondeu à verificação `--version`; o ZIP de código-fonte foi extraído e validado quanto aos ficheiros essenciais, permissões e ausência de `.env`.

Esta execução valida a CLI, os testes unitários/contratuais, o self-test offline e o processo de empacotamento Linux. Não equivale a testes end-to-end com serviços Docker reais, PostgreSQL, Redis ou SDKMAN, nem a uma certificação de segurança.

## CI histórica — versão 0.5.1-SNAPSHOT

- Workflow: GitHub Actions, job **Build and test (Java 21)**.
- Execução: [run #48](https://github.com/BleyneAlviza/Jinit/actions/runs/47771452933).
- Commit validado: `79891dbd3953497ac97f0554dbe2b88043738e65`.
- Ambiente: GitHub-hosted runner, Eclipse Temurin JDK 21.
- `mvn --batch-mode --no-transfer-progress clean verify`: **101 testes, 0 falhas, 0 erros, 0 ignorados**; BUILD SUCCESS.
- `bash scripts/build.sh`: build standalone concluído e **63 verificações offline passaram**.
- Resultado do workflow: **SUCCESS**. As duas etapas de validação terminaram com código de saída 0.

Esta execução valida a CLI, os testes unitários/contratuais e o self-test offline. Não equivale a testes end-to-end com serviços Docker reais, PostgreSQL, Redis ou SDKMAN, nem a uma certificação de segurança.

## Registo histórico da validação local de 0.5.0

## Ambiente

- OpenJDK/JDK 21.0.12.1.
- Apache Maven 3.8.7.
- `javac`, `jar`, `jpackage`, `tar`, `zip` e `unzip` disponíveis.
- Acesso ao Spring Initializr e ao Maven Central durante a geração e os testes.
- Docker CLI 29.1.3 detectado; o daemon não foi exercitado.
- SDKMAN não instalado.
- Projectos descartáveis: `/tmp/jinit-validation/auth-demo` (layered) e `/tmp/jinit-validation/auth-hex` (hexagonal).

## Suite JUnit do JInit — registo local de 0.5.0

Comando: `mvn clean test`
Resultado: **95 testes, 0 falhas, 0 erros, 0 ignorados**, código de saída 0.

| Classe de teste | Testes | Resultado |
|---|---:|---|
| `InitializrClientTest` | 14 | PASS |
| `JavaPackageValidatorTest` | 22 | PASS |
| `GenerationTest` | 9 | PASS |
| `CliContractTest` | 6 | PASS |
| `AuthenticationConfigTest` | 5 | PASS |
| `GeneratedScriptsTest` | 5 | PASS |
| `AuthenticationGeneratorTest` | 5 | PASS |
| `MenuTest` | 4 | PASS |
| `ArchitectureGeneratorTest` | 4 | PASS |
| `LocalizationTest` | 4 | PASS |
| `InputNormalizerTest` | 4 | PASS |
| `SecurityConfigValidatorTest` | 4 | PASS |
| `DoctorTest` | 3 | PASS |
| `SecurityProfileTest` | 2 | PASS |
| `UserPreferencesTest` | 2 | PASS |
| `PackagingContractTest` | 2 | PASS |
| **Total** | **95** | **PASS** |

Cobertura relevante da suite:

- HTTP 400/401/403/404/429/500/502/503, timeout e recusa de ligação do Initializr.
- Metadados malformados, cache ilegível/falha de escrita e fallback explícito.
- ZIP vazio, truncado, sobredimensionado, com duplicados, symlink, path traversal, ZIP64 inconsistente e nomes inseguros.
- Contratos reais da CLI: `--version`, `--help`, comandos/opções desconhecidos, opções duplicadas, validação pré-rede, `start` fora de projecto, persistência de idioma.
- Scripts gerados: bootstrap idempotente, `.env` modo `600`, geração de segredos, rotação de chaves, ZIP do projecto sem `.env`/build, README sem `chmod` redundante.
- `doctor --fix`: reparação de permissões, idempotência, recusa fora do projecto, projecto desconhecido sem reparações.
- Empacotamento: exactamente dois arquivos, scripts executáveis, extracção limpa, ausência de ficheiro de checksums separado.

## Self-test offline

Comando: `./scripts/build.sh`
Resultado: **63 verificações passaram**, código de saída 0.

Inclui geração de projectos sintéticos, verificação de `doctor`, scripts de ambiente, rotação de chaves, configuração de autenticação, mensagens `MessageFormat`, idioma da documentação, permissões e novos guardas contra regressões de JWT/autenticação.

## Aplicação Spring Boot gerada

Projecto `auth-demo`:

- Java 21, Spring Boot 4.2.0, arquitectura layered.
- H2 em memória, JWT HS512, BCrypt strength 12, login por email, registo público.
- Perfil standard com rate limit Redis desactivado apenas no perfil de teste.
- 20 testes gerados.

Comando: `./mvnw verify`
Resultado: **20 testes, 0 falhas, 0 erros, 0 ignorados**, código de saída 0. O `verify` inclui compilação, testes e empacotamento.

| Classe de teste gerada | Testes | Resultado |
|---|---:|---|
| `AuthFlowTest` | 6 | PASS |
| `AuthApiAuthorizationTest` | 4 | PASS |
| `JwtNegativeCasesTest` | 4 | PASS |
| `SecurityBaselineStructureTest` | 4 | PASS |
| `AuthDemoApplicationTests` | 1 | PASS |
| `JwtKeyRotationTest` | 1 | PASS |
| **Total** | **20** | **PASS** |

### Segunda aplicação: hexagonal

Para validar a correcção de packages entre arquitecturas, foi gerado `auth-hex` com arquitectura hexagonal, Java 21, Spring Boot 4.2.0, H2 e JWT/BCrypt. Comando: `./mvnw test`. Resultado: **20 testes, 0 falhas, 0 erros, 0 ignorados**, código de saída 0. O teste `JwtNegativeCasesTest` foi colocado em `config.security`, onde vivem as classes JWT, e não no package específico da arquitectura.

Cenários exercitados nas aplicações reais:

- Registo, login, refresh rotativo, detecção de replay, logout e revogação.
- Duas tentativas concorrentes de refresh: apenas uma cria sucessor válido.
- Logout de um utilizador não revoga o refresh token de outro.
- Conta desactivada não renova tokens; credenciais inválidas são rejeitadas.
- Password armazenada com o encoder configurado, nunca em texto simples.
- RBAC: anónimo recebe 401; utilizador comum recebe 403 em `/api/admin/**`; admin recebe 200.
- Registo público com `roles` no corpo é rejeitado com 400.
- Registo duplicado é rejeitado com 409.
- JWT válido é aceite; JWT malformado, `alg=none`, `kid` desconhecido, assinatura errada, expirado, issuer errado e audience errada recebem 401.
- Rotação de chaves: token assinado com a chave anterior continua válido durante a janela; novos tokens usam a chave actual.

## Defeitos reproduzidos e corrigidos

### 1. JWT inválido devolvia HTTP 500

Teste que reproduziu: `JwtNegativeCasesTest.malformedAndAlgorithmNoneTokensAreRejected`.
Evidência: `AuthenticationServiceException` originada em `JwtAuthenticationProvider.getJwt`, propagada como erro 500. No Spring Security 7, `JwtException` genérica é convertida em `AuthenticationServiceException` e re-lançada; apenas `BadJwtException` produz `InvalidBearerTokenException` e 401.

Correcção: `RotatingJwtDecoder` passou a lançar `BadJwtException` para todas as falhas de validação de token. Os testes de JWT malformado, `alg=none`, assinatura errada, `kid` desconhecido, expiração, issuer e audience passaram a receber 401.

### 2. Registo duplicado devolvia HTTP 500

Teste que reproduziu: `AuthApiAuthorizationTest.duplicateRegistrationIsRejectedWithConflict`.
Evidência: `AuthException` era capturada pelo `GlobalExceptionHandler` genérico (`Exception`) antes do `AuthExceptionHandler`, produzindo 500 em vez de 409.

Correcção: `AuthExceptionHandler` anotado com `@Order(Ordered.HIGHEST_PRECEDENCE)`. O registo duplicado passou a responder 409; os restantes erros de autenticação mantêm os estados definidos.

## Empacotamento

Comando: `./scripts/package.sh`
Resultado: código de saída 0.

| Artefacto | Tamanho | Verificação |
|---|---:|---|
| `dist/jinit-0.5.0-SNAPSHOT-linux.tar.gz` | 55 MB | Extraído; `jinit/bin/jinit --version` executado com sucesso |
| `dist/jinit-0.5.0-SNAPSHOT-source.zip` | 165 KB | Extraído; `scripts/build.sh` reconstruiu o JAR e executou 63 self-tests |

Verificações adicionais:

- `dist/` contém exactamente os dois artefactos; não existe `jinit.jar`, `SHA256SUMS.txt` nem arquivos de versões anteriores.
- Nenhum dos arquivos contém `.env`.
- `bin/jinit`, `scripts/build.sh`, `scripts/test.sh` e `scripts/package.sh` mantêm permissão de execução no ZIP.
- O launcher do tarball responde a `--version`.
- O JAR reconstruído a partir do ZIP responde `jinit 0.5.0-SNAPSHOT`.

## Comandos de diagnóstico executados

- `jinit doctor /tmp/jinit-validation/auth-demo`: estrutura, Java, `javac`, Maven, wrapper, scripts, `.env`, manifesto, perfil, Docker CLI, porta 8080 e Initializr passaram. Terminou com código 1 apenas porque `localhost:6379` não tinha Redis externo; a mensagem distingue Redis externo de Redis gerido por Docker.
- `jinit start /tmp/jinit-validation/auth-demo --dry-run`: mostrou o plano e terminou com código 0 sem criar ficheiros.
- O arranque real de `auth-demo` com `spring-boot:run` não foi executado por falta de Redis externo; os testes Spring Boot usam H2 e rate limit desactivado no perfil de teste.

## Bloqueios e limitações

| Item | Estado | Motivo |
|---|---|---|
| Docker Compose, PostgreSQL, Redis e Testcontainers | NÃO EXECUTADO | Comandos Docker bloqueados pela política do ambiente; Redis externo indisponível |
| `jinit java install` / `jinit java pin` reais | NÃO EXECUTADO | SDKMAN não instalado; apenas validação sintética e de argumentos |
| `spring-boot:run` real de `auth-demo` | BLOQUEADO | Redis externo em falta; `doctor` termina com código 1 |
| Arquitecturas clean e modular como aplicação compilada | NÃO EXECUTADO | Layered e hexagonal foram geradas e testadas; clean e modular têm cobertura unitária de geração |
| Frontend/browser | NÃO APLICÁVEL | O JInit gera APIs Spring Boot, não uma UI |
| Certificação de produção | NÃO EMITIDA | Testes locais não substituem revisão de segurança, carga, backups e infraestrutura |

## Conclusão

Para o âmbito executado, a release 0.5.0-SNAPSHOT compila, passa 95 testes JUnit, 63 verificações offline e 40 testes em duas aplicações Spring Boot geradas (layered e hexagonal), incluindo cenários negativos de autenticação/autorização e concorrência de refresh tokens. Dois defeitos reais de HTTP 500 foram reproduzidos e corrigidos. O empacotamento foi verificado de ponta a ponta e deixou exactamente os dois artefactos pedidos.

Esta conclusão não cobre Docker/PostgreSQL/Redis reais, SDKMAN real, outras arquitecturas em runtime nem certificação de segurança para produção.
