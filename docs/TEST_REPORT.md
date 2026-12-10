# Relatório de testes — JInit 0.6.0-SNAPSHOT

Este relatório regista a validação local da versão 0.6.0-SNAPSHOT na branch `feat/0.6.0`. A branch não foi empurrada; por isso, não existe execução de CI remota para estes commits. Resultados não executados são apresentados explicitamente como bloqueados, e não como aprovados.

## Resumo executivo

| Âmbito | Resultado | Evidência |
|---|---|---|
| Suite JInit, JDK 21.0.13.1 | **108 testes, 0 falhas, 0 erros, 0 ignorados** | `mvn --batch-mode --no-transfer-progress clean verify`, exit 0 |
| Suite JInit, Zulu JDK 25.0.1 | **108 testes, 0 falhas, 0 erros, 0 ignorados** | `mvn --batch-mode --no-transfer-progress clean verify`, exit 0 |
| Self-test offline, JDK 21 e 25 | **63 verificações** em cada runtime | `bash scripts/build.sh`, exit 0 |
| Arquitecturas Java 21, H2, sem autenticação | **4 × 7 = 28 testes**; 4 aplicações arrancadas e encerradas | `./mvnw clean verify`, `java -jar`, HTTP 200 |
| Arquitecturas Java 21, H2, JWT | **4 × 21 = 84 testes**; 4 aplicações arrancadas e fluxo real | `./mvnw clean verify`, registo/login/refresh/me/RBAC |
| Arquitecturas Java 17, H2, sem autenticação | **4 × 7 = 28 testes** | OpenJDK 17.0.21.1, `./mvnw clean verify` |
| Arquitecturas Java 25, Docker/PostgreSQL/Redis/JWT | **4 × 21 = 84 testes** | Zulu JDK 25.0.1, `./mvnw clean verify` |
| Docker estático | **4/4 projectos válidos** | YAML e Dockerfile verificados; nenhum contentor iniciado |

Total de testes em aplicações geradas: **28 + 84 + 28 + 84 = 224**, todos com 0 falhas, 0 erros e 0 ignorados. Estes projectos são descartáveis e foram criados em `/tmp`, fora do repositório.

## Ambiente

- Linux, JDK 21.0.13.1 (runtime predefinido), OpenJDK 17.0.21.1 e Zulu OpenJDK 25.0.1.
- Apache Maven 3.8.7 para o JInit; Maven Wrapper nos projectos gerados.
- Acesso ao Spring Initializr e ao Maven Central.
- Docker CLI 29.1.3, daemon acessível e Docker Compose v5.5.1, verificados pelo `jinit doctor`.
- Contentores Docker **não iniciados**, por instrução explícita.
- SDKMAN não instalado.

## Suite JUnit do JInit

Comando nos dois runtimes:

```bash
mvn --batch-mode --no-transfer-progress clean verify
```

Resultado: **108 testes, 0 falhas, 0 erros, 0 ignorados**, `BUILD SUCCESS`, código de saída 0, em JDK 21.0.13.1 e em Zulu JDK 25.0.1.

A suite cobre, entre outros:

- contratos da CLI (`--version`, `--help`, opções desconhecidas/duplicadas, validação antes da rede);
- validação de packages, perfis, autenticação, configuração de segurança e manifesto;
- cliente Initializr, cache, timeouts, respostas HTTP e ZIPs hostis;
- scripts gerados, bootstrap idempotente, permissões de `.env`, rotação de chaves e empacotamento;
- `doctor` e `doctor --fix`, incluindo permissões e recusa de caminhos fora do projecto;
- geração das quatro arquitecturas e das variantes de autenticação;
- regressões de localização, incluindo a formatação de `MessageFormat`;
- regressão específica que impede Docker com Java 27 enquanto a imagem Maven oficial não existir.

O JInit continua compilado com `javac --release 21`; os testes correram no runtime Java 25 sem alterar o bytecode de destino.

## Self-test offline

Comando:

```bash
bash scripts/build.sh
```

Resultado: **63 verificações passaram**, código de saída 0, em JDK 21 e JDK 25. O self-test gera projectos sintéticos, executa `doctor`, valida scripts de ambiente, rotação de chaves, configuração de autenticação, mensagens formatadas, idioma da documentação e permissões.

## Aplicações geradas

### Java 21, quatro arquitecturas, H2

Projectos em `/tmp/jinit-release-baseline`:

| Arquitectura | Testes | `clean verify` | Arranque | HTTP | Encerramento |
|---|---:|---|---|---|---|
| Layered | 7 | PASS | PASS | `/actuator/health` 200; `/api/public/ping` 200 | gracioso após `SIGTERM` |
| Hexagonal | 7 | PASS | PASS | `/actuator/health` 200; `/api/public/health` 200 | gracioso após `SIGTERM` |
| Clean | 7 | PASS | PASS | `/actuator/health` 200; `/api/public/health` 200 | gracioso após `SIGTERM` |
| Modular | 7 | PASS | PASS | `/actuator/health` 200 | gracioso após `SIGTERM` |

As quatro aplicações arrancaram em portas distintas (`18081`–`18084`), responderam a pedidos HTTP e fecharam as portas após `SIGTERM`. Os logs registaram `Graceful shutdown complete` nas quatro. O projecto Modular não gera um controlador público de demonstração; por isso, a verificação HTTP usou o endpoint de health do Actuator.

### Java 21, quatro arquitecturas, JWT/BCrypt

Projectos em `/tmp/jinit-release-auth`, com Spring Boot 4.2.0, H2 e perfil `development`:

| Arquitectura | Testes | `clean verify` | Arranque | Registo/Login/Me/Refresh | Admin com `ROLE_USER` |
|---|---:|---|---|---|---|
| Layered | 21 | PASS | PASS | 200/200/200/200 | 403 |
| Hexagonal | 21 | PASS | PASS | 200/200/200/200 | 403 |
| Clean | 21 | PASS | PASS | 200/200/200/200 | 403 |
| Modular | 21 | PASS | PASS | 200/200/200/200 | 403 |

As quatro aplicações arrancaram em portas `18101`–`18104`, executaram o fluxo real por HTTP e encerraram graciosamente. O endpoint `/api/admin/ping` devolveu 403 para um utilizador com `ROLE_USER`, confirmando a autorização negativa. Os testes gerados também cobrem o caminho positivo de administrador, replay de refresh tokens, JWT inválido, conta desactivada e rotação de chaves.

### Java 17, quatro arquitecturas, H2

Projectos em `/tmp/jinit-release-java17`, compilados com OpenJDK 17.0.21.1:

| Arquitectura | Testes | `clean verify` |
|---|---:|---|
| Layered | 7 | PASS |
| Hexagonal | 7 | PASS |
| Clean | 7 | PASS |
| Modular | 7 | PASS |

As quatro combinações foram aceites pelo Spring Initializr em tempo real com Spring Boot 4.2.0 e Java 17. Não foi executado arranque separado desta matriz; o arranque das quatro arquitecturas foi validado na matriz Java 21.

### Java 25, Docker/PostgreSQL/Redis/JWT

Projectos em `/tmp/jinit-release-docker`, compilados com Zulu JDK 25.0.1:

| Arquitectura | Testes | `clean verify` | Dockerfile `ARG` | Compose estático |
|---|---:|---|---|---|
| Layered | 21 | PASS | 25 | PASS |
| Hexagonal | 21 | PASS | 25 | PASS |
| Clean | 21 | PASS | 25 | PASS |
| Modular | 21 | PASS | 25 | PASS |

Os testes usam H2 e desactivam o rate limit apenas no perfil de teste; por isso, não foi necessária uma ligação real a PostgreSQL/Redis para `clean verify`. As aplicações desta matriz não foram arrancadas como processo normal, porque o perfil `standard` exige serviços que não foram iniciados.

## Docker — validação estática

Para cada um dos quatro projectos Java 25 foram verificados:

- `compose.yaml` analisado com parser YAML (PyYAML 6.0.1), sem erros de sintaxe;
- serviços `postgres` e `redis`, com imagens e healthchecks;
- portas publicadas apenas em `127.0.0.1`;
- volumes `postgres_data` e `redis_data`;
- `REDIS_PASSWORD` e `DATABASE_PASSWORD` obrigatórios através de `${VAR:?mensagem}`;
- Dockerfile com `ARG JAVA_VERSION=25`, `maven:3.9-eclipse-temurin-${JAVA_VERSION}`, `eclipse-temurin:${JAVA_VERSION}-jre`, utilizador `app` sem privilégios e `COPY` do JAR;
- `.dockerignore` com `target/`, `.git/` e `.env`;
- `.env.example` com os segredos necessários e sem valores reais;
- `application-docker.yml` com `postgres:5432` e `redis` para execução dentro da rede Compose;
- guia Docker sem instruir a aplicação no host a usar o perfil `docker`.

As imagens oficiais `maven:3.9-eclipse-temurin-{17,21,25}` e `eclipse-temurin:{17,21,25}-jre` foram confirmadas no Docker Hub. A imagem Maven para Java 27 não existe; por isso, o JInit recusa `--docker true` com Java 27 e indica para gerar sem Docker ou escolher Java 25.

O `jinit doctor` foi executado com o JDK 25 e confirmou:

```text
[PASS] Docker daemon is available: Docker version 29.1.3, build 29.1.3-0ubuntu3~24.04.2; Docker Compose version v5.5.1
```

O mesmo diagnóstico terminou com exit 1 apenas porque Redis (`localhost:6379`) e PostgreSQL (`127.0.0.1:5432`) não estavam a correr. As mensagens dizem explicitamente que o projecto gerado continua válido e que os serviços podem ser iniciados com `docker compose up -d`.

## Empacotamento

Comando: `bash scripts/package.sh`.

O empacotamento desta versão cria exactamente:

- `dist/jinit-0.6.0-SNAPSHOT-linux.tar.gz`;
- `dist/jinit-0.6.0-SNAPSHOT-source.zip`.

O script verifica a extracção dos dois arquivos, permissões de execução, launcher, ficheiros essenciais e ausência de `.env`. Os tamanhos e hashes finais são os impressos pela execução registada no fecho desta versão.

## Defeitos encontrados e corrigidos

1. **Fronteiras de autenticação em Hexagonal/Clean** — modelos JPA e repositórios Spring Data estavam a ser usados dentro da aplicação. Foram substituídos por modelos de domínio puros, portas de saída e adaptadores na infraestrutura. O teste estrutural gerado passou a impor a direcção das dependências.
2. **Dockerfile fixo em Java 21** — um projecto Java 25 não podia ser compilado pela imagem. O Dockerfile passou a usar `ARG JAVA_VERSION` e imagens correspondentes.
3. **Guia Docker contraditório** — a aplicação no host era instruída a usar o perfil `docker`, que aponta para nomes internos do Compose. O guia passou a usar o perfil predefinido no host e reservou o perfil `docker` para execução dentro da rede Compose.
4. **Credenciais Redis vazias** — `doctor` não respeitava correctamente `REDIS_PASSWORD=` explícito no `.env`. Corrigida a precedência.
5. **`MessageFormat` com apóstrofo** — a mensagem inglesa `project's` impedia a substituição de `{0}`. A mensagem foi escapada e foi adicionada uma regressão de localização.
6. **Docker/Java 27** — a geração produzia um Dockerfile com uma imagem inexistente. Passou a falhar cedo, com mensagem accionável, antes de criar o projecto.

## Bloqueios e limitações

| Item | Estado | Motivo |
|---|---|---|
| `docker compose up`, criação de contentores | NÃO EXECUTADO | Instrução explícita do utilizador; harness também bloqueia comandos Docker directos |
| Ligação real a PostgreSQL/Redis | NÃO EXECUTADO | Serviços não iniciados |
| `docker compose config` pela CLI | NÃO EXECUTADO | Comandos Docker directos bloqueados; YAML validado estaticamente |
| Build real das imagens Docker | NÃO EXECUTADO | Imagens base confirmadas no Docker Hub, mas nenhum build/run de contentor foi feito |
| Java 27 | NÃO COMPILADO | Sem JDK 27 no ambiente; Docker recusado por falta de imagem Maven oficial |
| SDKMAN real | NÃO EXECUTADO | SDKMAN não instalado |
| CI remota 0.6.0 | NÃO EXECUTADA | Branch não empurrada, por instrução |
| Certificação de produção | NÃO EMITIDA | Testes locais não substituem SAST/DAST, revisão independente, carga e infraestrutura |

## Conclusão

A 0.6.0-SNAPSHOT passou a suite JInit (108 testes) em Java 21 e Java 25, o self-test offline (63 verificações) e 224 testes em aplicações geradas que cobrem as quatro arquitecturas, Java 17/21/25, autenticação JWT e configuração Docker/PostgreSQL/Redis. As quatro arquitecturas Java 21 e as quatro variantes com JWT arrancaram, responderam por HTTP e encerraram graciosamente. Os artefactos Docker foram validados estaticamente, mas nenhum contentor foi iniciado, pelo que a integração real com PostgreSQL/Redis continua por validar.
