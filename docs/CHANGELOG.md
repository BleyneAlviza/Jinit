# Changelog

## 1.1.0-SNAPSHOT — em desenvolvimento (2026-12-16)

- Menus multi-selecção com paginação em páginas de 12 itens, pesquisa por nome/descrição/ID e selecção preservada entre páginas.
- Renderização de ecrã único em terminais ANSI, fallback numerado sem TTY e limites de largura para evitar quebras de linha.
- Catálogo de dependências específico da versão Spring Boot escolhida; dependências já incluídas pela configuração deixam de aparecer repetidas.
- JPA fica seleccionável quando ainda não existe persistência; a escolha exige PostgreSQL, MySQL ou H2.
- Testes de regressão para paginação, pesquisa, preservação da selecção e pré-condições da dependência JPA.
- Correcção do volume temporário do scan passivo OWASP ZAP na CI; a nova execução ainda tem de confirmar o resultado.
- Normaliza o Maven Wrapper dos projectos gerados para uma distribuição estável 3.10.3 alojada no Maven Central e rejeita ficheiros de propriedades ambíguos ou através de links simbólicos.
- Continua em Snapshot: não cria tag nem GitHub Release nesta fase.


## Hardening adicional de produção — 2026-12-13

Branch separada: `fix/1.0.0-production-hardening-20261213` (base `feat/1.0.0`). Não constitui release nem altera `main`.

- **Start:** limites para verificação Docker, bootstrap, Compose e readiness do Maven; execução dos scripts a partir de snapshots privados.
- **TOCTOU:** snapshots isolados para scripts do projecto, com verificação de identidade/metadados e testes de substituição do ficheiro original.
- **Webhooks:** rejeição de corpos HTTP acima de 1 000 000 bytes (413) antes de HMAC/persistência, incluindo leitura chunked.
- **Doctor:** hosts/portas de Redis e base de dados vêm apenas do ambiente confiável do processo, não do `.env` do projecto.
- **Updaters:** validação equivalente de origem/caminho HTTPS dos assets no Linux e Windows; harnesses com URLs maliciosos.
- **ProcessRunner:** termina descendentes observados, confirma o seu estado e comunica `TERMINATION_FAILED` quando não consegue confirmar a terminação. Continua a existir uma limitação de corrida residual sem grupos de processos POSIX/Windows Job Objects.

Validação no commit de código `243ff78`: [CI #347](https://github.com/BleyneAlviza/Jinit/actions/runs/49155559923) — Linux/Windows × Java 21/25, suite JInit 170 testes por job sem falhas/erros, projecto gerado com todos os módulos 37 testes sem falhas/erros; [Security #180](https://github.com/BleyneAlviza/Jinit/actions/runs/49155559920) — Gitleaks, CodeQL e Trivy aprovados. O relatório completo e limitações constam em `docs/PRODUCTION-HARDENING-2026-12.md`.

A branch é uma candidata de hardening validada por CI, não uma declaração de produção certificada. Permanecem as validações manuais de arranque real, integrações externas e a limitação de isolamento de processos descendentes.

## Repositório público — 2026-12-11

O repositório passou a público após auditoria de privacidade (sem segredos, `.env` ou outputs tracked; 1 path local removido da documentação histórica). A Release `v1.0.0-rc.3` continua pendente de reexecução do workflow após resolução do billing da conta GitHub — não foi publicada.

## 1.0.0-rc.3 — 10-12-2026 (pré-release)

Publica-se a `v1.0.0-rc.3` sobre o commit validado pela CI (`112b501` + docs do professor), sem tocar em `v1.0.0-rc.2`. Inclui mensagem/guia para o teste manual Windows (`docs/PROFESSOR_RC3_MESSAGE.md`, `docs/RC_TESTING_WINDOWS.md` actualizados para rc.3).

## 1.0.0-rc.2 — 10-12-2026 (pré-release)

Remediação completa das seis observações da validação externa, com testes de regressão:

- **F1 (crítico) timeout de processos:** novo `ProcessRunner` com drenagem concorrente limitada, timeout independente da leitura, terminação graciosa/forçada e resultado estruturado; migrados `JavaToolchainManager`, menus de terminal e diagnóstico.
- **F2 (crítico) idempotência de pagamentos (projectos gerados):** ciclo de vida `IN_PROGRESS/SUCCEEDED/RETRYABLE_FAILURE/PERMANENT_FAILURE/UNKNOWN` com fingerprint SHA-256 do pedido, expiração da reserva, chave estável do fornecedor, replay de respostas e reconciliação de UNKNOWN sem nova cobrança.
- **F3 (crítico) diagnóstico:** credenciais Redis apenas do ambiente do processo; passwords do `.env` do projecto nunca são enviadas nem registadas; falha de autenticação distinta e sem segredos nas saídas.
- **F4 (médio) `start`:** `ProjectScriptGuard` rejeita scripts (wrapper Maven, bootstrap, Compose) que escapam à raiz do projecto por symlink/junction, revalidando imediatamente antes da execução.
- **F5 (médio) webhooks (gerados):** fingerprint canónica do payload verificado (insensível a formatação); mesmo ID + mesmo fingerprint = replay aceite; mesmo ID + dados diferentes = `409` registado como conflito de segurança, sem substituir o original.
- **F6 (médio) arquitectura Modular:** documentada honestamente como package-modular num módulo Maven único, não JPMS, com evidência e caminho de migração em `docs/MODULAR.md` (os JARs Spring actuais são automatic modules sem `module-info`).
- Refactor: `JInit.java` de 1045 para ~570 linhas (`StartCommand`, `DoctorCommand`, `CreateCommand` extraídos, comportamento CLI preservado).
- Release: validação explícita de versão no workflow (dispatch manual nunca usa o nome da branch), tags `-rc.*` publicadas como pré-release, actualizadores com token fora da linha de comandos, atalho já-actualizado e rejeição de ligações perigosas nos pacotes; harness `scripts/test-update.sh` em CI.
- Suite JInit: 166 testes (0 falhas); projecto gerado com todos os módulos: 35 testes (0 falhas), incluindo os novos testes gerados de pagamentos/webhooks. CI e segurança aprovadas (runs 48624471222 / 48624471006).

A primeira tentativa `v1.0.0-rc.1` falhou na suite de release porque `CliContractTest` comparava contra `1.0.0-SNAPSHOT` hardcoded; corrigido para derivar de `Brand.VERSION`. Nenhuma release foi publicada a partir de `rc.1` (tag superseded; remoção aguarda aprovação do proprietário).

A release estável `v1.0.0` permanece bloqueada até à validação manual do proprietário (Linux) e do professor (Windows) — ver `docs/RC_TESTING_LINUX.md` e `docs/RC_TESTING_WINDOWS.md`.

## Validação CI — 10-12-2026

- CI #291 aprovada em Linux e Windows, com JDK 21 e 25.
- Suite JInit: 142 testes por ambiente, sem falhas ou erros; testes ignorados são condicionais à plataforma.
- Self-test: 67 verificações Linux e 69 Windows, todas aprovadas.
- Projecto gerado com todos os módulos: 21 testes, 0 falhas/erros e 2 ignorados.
- Gitleaks, CodeQL e Trivy aprovados; SBOM CycloneDX gerado.
- O wizard filtra os pacotes adicionais pelo catálogo da versão Spring Boot escolhida.
- Não foi criada release/tag 1.0.0; a versão permanece Snapshot e as limitações de integração constam em SECURITY-SCOPE.md.

## 1.0.0-SNAPSHOT — scaffold modular, internacionalização e actualizações

### Complementos desta revisão
- Adiciona selecção independente de pacotes adicionais do Spring Initializr através de --packages, com opções derivadas do catálogo da versão Boot escolhida, validação, dependências Maven e registo em jinit-manifest.json.
- Reforça Payments: exige autenticação, recebe Idempotency-Key, associa a reserva ao utilizador autenticado e armazena apenas hash SHA-256 namespaced com inserção única atómica.
- Reforça Webhooks: permite a rota pública só quando o módulo está seleccionado, valida HMAC-SHA256 e timestamp, exige ID de evento e persiste o ID e o hash do payload para deduplicação.
- ProjectValidator verifica a presença dos ficheiros e contratos de segurança essenciais dos módulos Payments e Webhooks.
- Acrescenta testes para selecção de pacotes, dependências, manifesto, autenticação de Payments, storage de idempotência, dependência persistente de Webhooks e rota pública condicional.
- Documenta limites explícitos: ausência de adapter de pagamento, processamento/reconciliação de fornecedor, expiração e replay da resposta de idempotência; outros módulos avançados continuam scaffolds/contratos até integração.
- README PT/EN, guia da CLI e documentos I18N/OWASP/SECURITY-SCOPE passam a descrever a branch 1.0 e os limites reais.

### Personalização do projecto
- Separa a escolha da arquitectura da selecção de componentes e módulos funcionais.
- Adiciona selecção de Controller, Service, Repository, Entity, DTO, Mapper, Exception e Configuration.
- Adiciona módulos Payments, Webhooks, Idempotency, Account Recovery, Resource Ownership/IDOR, Notifications, Audit, Secure Uploads, MFA TOTP, WebAuthn, SSRF Protection, Password Breach Check, Field Encryption, Observability e Supply Chain Security.
- Supply Chain Security gera Dependabot, Gitleaks, CodeQL, Trivy e CycloneDX SBOM; os resultados ficam disponíveis como artefactos de CI.
- Resolve pré-requisitos e dependências conhecidos; Payments inclui Webhooks e Idempotency e exige base de dados/JPA.
- Regista componentes e módulos seleccionados em jinit-manifest.json e valida estruturas e dependências geradas.
- A arquitectura Modular deixa de forçar módulos de negócio que o utilizador não seleccionou.
- A selecção de componentes gera classes nas camadas próprias de Layered, Hexagonal, Clean e Modular; o Mapper recebe os packages certos de Entity e DTO.

### Português e inglês
- Separa o idioma da interface do idioma do projecto gerado.
- Os métodos próprios dos scaffolds e comentários localizados seguem o idioma PT/EN; nomes de classes, packages, módulos e atributos técnicos de segurança permanecem em inglês.
- Contratos exigidos por Java/Spring/JPA e métodos derivados do Spring Data mantêm-se em inglês para compatibilidade.

### Distribuição e actualização
- Adiciona scripts de instalação remota para Linux/Windows através de GitHub Releases.
- Adiciona jinit update com verificação SHA-256, validação da versão do executável e substituição com recuperação.
- Adiciona workflow de publicação de Releases com pacotes Linux/Windows e SHA256SUMS.txt.
- A publicação depende de uma tag v* e de acesso à Release; o repositório ainda é privado nesta fase.

### Limitações explícitas
- Módulos de pagamentos, MFA TOTP, WebAuthn, uploads, SSRF, password breach check e field encryption fornecem scaffolds/contratos; não representam integrações completas nem certificação de segurança.
- O menu multi-select apresenta checkboxes adaptáveis a 1, 2 ou 3 colunas; em terminais interactivos permite navegar com setas, marcar/desmarcar com Espaço, limpar com C e confirmar com Enter. Em CI e terminais sem TTY mantém a entrada numerada.
- A CI e testes locais da branch são pré-requisitos antes de publicar a tag 1.0.0.

## 0.7.0-SNAPSHOT — portabilidade, base de dados e baseline de segurança

### Windows e Linux

- Adiciona scripts PowerShell para compilar, empacotar, instalar e remover o JInit no Windows.
- Gera uma app-image Windows x64 com jpackage, jinit.exe e runtime Java incluído; valida a extracção e execução do launcher.
- A instalação Windows é por utilizador, cria o comando jinit.cmd e acrescenta a pasta bin ao PATH do utilizador.
- O instalador Linux instala a app-image com runtime incluído em ~/.local/lib/jinit/app e o launcher em ~/.local/bin/jinit; não exige Java separado no PATH depois da instalação.
- O instalador Linux persiste ~/.local/bin no perfil Bash/Zsh e o desinstalador remove o launcher e a app-image.
- A CI cobre Linux e Windows em JDK 21 e JDK 25, incluindo build, self-test, empacotamento e instalação do comando global.

### Geração de projectos

- MySQL passa a ser uma opção de base de dados com dependência Spring Initializr, driver Maven, configuração JDBC e serviço Compose.
- Docker activo gera application.yml; Docker desactivado gera application.properties. PostgreSQL, MySQL, H2 e Redis são seleccionados conforme as opções do projecto.
- Corrige a geração de application-docker.yml para evitar uma chave spring duplicada na combinação MySQL + Redis.
- JInit mantém as quatro arquitecturas Layered, Hexagonal, Clean e Modular e as opções de autenticação JWT/none.
- JWT é a opção de autenticação predefinida; o registo público continua desactivado por omissão e o bootstrap administrativo é explícito.

### Segurança e testes

- Corrige o parser PowerShell do self-test, passando o caminho via EncodedCommand e preservando espaços/acentos.
- Os ZIPs de projecto gerados no Windows excluem .env, .env.local e .env.production, preservando .env.example.
- Acrescenta testes para MySQL sem Docker, MySQL + Redis com Docker e exclusão de segredos no arquivo PowerShell.
- Actualiza OWASP-COVERAGE.md e SECURITY-SCOPE.md para descreverem os controlos realmente gerados e os limites que permanecem.
- A documentação de instalação, distribuição e requisitos é alinhada com os pacotes Linux e Windows.

### Limitações conhecidas

- O menu interactivo continua numerado; navegação por setas e checkboxes multi-selecção ainda não foram implementadas.
- A validação Docker desta fase cobre geração, configuração e diagnóstico; ligação real a PostgreSQL/MySQL/Redis e arranque de contentores continuam a exigir uma matriz de integração separada.
- MFA, recuperação de password, verificação de email, OAuth2/OIDC de login, quotas por conta, análise CVE/SBOM, SAST/DAST e pentest independente não fazem parte desta baseline.
- A baseline de segurança reduz omissões, mas não constitui certificação nem garantia de ausência de vulnerabilidades.


## 0.6.0-SNAPSHOT — fronteiras de arquitectura e validação Docker

### Arquitectura e autenticação

- Hexagonal e Clean passam a usar modelos de domínio puros para `AppUser` e `RefreshToken`, sem anotações JPA/Spring.
- As portas de saída `UserRepository` e `RefreshTokenRepository` vivem em `application.port.out`; entidades JPA, repositórios Spring Data e adaptadores ficam na infraestrutura.
- O teste estrutural gerado verifica que o domínio não importa JPA/Spring e que a aplicação não importa a infraestrutura. Layered e Modular mantêm os modelos JPA nos respectivos módulos.
- As quatro arquitecturas foram compiladas e arrancadas em Java 21, com 7 testes cada; as quatro variantes com JWT foram compiladas e arrancadas com 21 testes cada.

### Docker e toolchain

- O Dockerfile usa `ARG JAVA_VERSION` e imagens `maven:3.9-eclipse-temurin-${JAVA_VERSION}` / `eclipse-temurin:${JAVA_VERSION}-jre`, em vez de fixar Java 21.
- A geração Docker para Java 27 é recusada enquanto não existir a imagem Maven oficial correspondente.
- O guia Docker separa a execução no host (portas publicadas em `localhost`, perfil predefinido) da execução dentro da rede Compose (`SPRING_PROFILES_ACTIVE=docker`, nomes `postgres`/`redis`).
- `doctor` valida o plugin Docker Compose depois do daemon e apresenta a versão detectada.
- As imagens Maven/Temurin 17, 21 e 25 foram confirmadas no Docker Hub; a configuração Compose foi validada estaticamente. Nenhum contentor foi iniciado.

### Diagnóstico e i18n

- Corrigida a precedência de credenciais Redis explicitamente vazias no `.env`.
- Corrigida a mensagem inglesa de compatibilidade do `javac`, cujo apóstrofo impedia a substituição de `{0}` pelo `MessageFormat`.
- Adicionada regressão de localização para impedir placeholders `{0}` em mensagens formatadas.

### Validação desta versão

- Suite JInit: **108 testes, 0 falhas, 0 erros, 0 ignorados** em JDK 21.0.13.1 e Zulu JDK 25.0.1.
- Self-test offline: **63 verificações** em ambos os runtimes.
- Aplicações geradas: Java 21 baseline **4 × 7 = 28 testes**; Java 17 **4 × 7 = 28**; Java 25 Docker/JWT **4 × 21 = 84**; autenticação Java 21 **4 × 21 = 84**.
- Empacotamento Linux e ZIP de código-fonte executado nesta versão; ver `TEST_REPORT.md` para contagens, tamanhos, hashes e bloqueios.

### Limitações

- `docker compose up`, criação de contentores, PostgreSQL/Redis reais e `docker compose config` pela CLI não foram executados neste ambiente.
- Java 27 não foi compilado; Java 27 com Docker é recusado.
- SDKMAN real não foi exercitado.
- A validação é local; a branch `feat/0.6.0` não foi empurrada nem validada por CI remota.

## 0.5.2-SNAPSHOT — compatibilidade de toolchain e instalação

### Diagnóstico Java

- Separada a exigência do runtime do JInit (Java 21+) da versão do compilador usada para projectos gerados.
- `doctor` deixa de rejeitar um JDK 17 apenas por ser inferior a 21 quando o manifesto do projecto também aponta para Java 17.
- Projectos cujo Java-alvo é superior ao `javac` disponível continuam bloqueados; ausência de compilador é reportada separadamente.

### Compatibilidade e distribuição

- CI executa a suite Maven e o self-test offline em JDK 21 e JDK 25, mantendo o bytecode do JInit em Java 21.
- CI valida também `scripts/package.sh` nos dois JDKs, incluindo criação/extracção do tarball Linux com runtime incluído e do ZIP de código-fonte.
- Documentação distingue JDK para compilar, runtime Java para executar JAR e runtime incluído na distribuição Linux `jpackage`.
- Nomes dos artefactos documentados alinhados com `0.5.2-SNAPSHOT`.

## 0.5.1-SNAPSHOT — estabilização e modularização

### Estrutura interna

- Dividido o antigo JInit.java (mais de 3.200 linhas) em fachada da CLI, construtor/validador de configuração e executor de autotestes.
- Separadas as templates de segurança, JWT, rate limiting, documentação e ficheiros dos projectos gerados.
- Dividido AuthenticationGenerator em templates de modelos/DTOs, fluxo de autenticação e documentação/testes gerados.
- Mantida a API de geração usada pela CLI e pelos testes para reduzir alterações comportamentais durante a refatoração.

### Diagnóstico e arranque

- doctor compara o Java-alvo do projecto com o compilador javac, sem confundir o runtime empacotado do JInit com o JDK escolhido.
- Verificações de comandos externos passam a considerar o código de saída e timeout; a execução drena a saída sem bloquear a espera pelo processo.
- Redis só é considerado pronto após PING/PONG, com autenticação quando REDIS_PASSWORD está configurada.
- O diagnóstico PostgreSQL identifica apenas a disponibilidade da porta TCP; não afirma validar credenciais nem permissões de base de dados.
- start aguarda até 60 segundos pela prontidão de Redis/PostgreSQL depois de arrancar os contentores.
- Corrigida a compatibilidade: Spring Boot 3.x e 4.x rejeitam Java inferior a 17; Boot 2.x mantém a compatibilidade mínima Java 8.
- .env e .env.* ignorados pelo Git, mantendo .env.example versionável.

### Integração contínua

- Adicionado GitHub Actions para executar mvn clean verify e o build/autoteste offline do JInit em JDK 21.
- A execução real da CI e os resultados finais desta versão ficam registados no relatório de testes após a validação da branch.

## 0.5.0-SNAPSHOT — robustez de geração, segurança testada e empacotamento verificável

### Geração e Initializr

- Metadados de Java/Spring Boot carregados dinamicamente, com cache tolerante a falhas e mensagens explícitas sobre metadados em cache.
- Rejeição local de combinações incompatíveis antes de qualquer pedido de rede.
- `InitializrClient` reforçado contra respostas HTTP de erro, timeout, recusa de ligação, metadados malformados e arquivos ZIP inválidos.
- Validação da directoria central, limites de tamanho/entradas, rejeição de ZIP64 inconsistente, arquivos vazios, duplicados, symlinks, path traversal e nomes inseguros.
- Nenhum projecto parcial é deixado quando a geração falha.
- `ProjectValidator` confirma a estrutura e os ficheiros obrigatórios antes de reportar sucesso.

### Diagnóstico e experiência de utilização

- `doctor` ampliado: runtime Java, `JAVA_HOME`, `javac`, Maven, wrapper, permissões, `.env` e segredo JWT, manifesto, perfil, Docker, Redis, PostgreSQL e portas.
- `doctor --fix` com reparações estritamente seguras e idempotentes, recusa de caminhos fora do projecto e protecção contra symlinks.
- Novo `start [pasta] [--yes] [--no-docker] [--dry-run]`: pré-voo, consentimento para `.env`, arranque opcional de Docker Compose e execução do Maven Wrapper.
- Mensagens de diagnóstico e de arranque em português e inglês.
- `--help` documenta `doctor --fix`, `start` e todas as opções de autenticação.

### Autenticação e testes gerados

- Testes gerados de autorização, registo duplicado, replay/concorrência de refresh tokens, conta desactivada, credenciais inválidas e rotação de chaves.
- Novos testes negativos de JWT: token malformado, `alg=none`, `kid` desconhecido, assinatura errada, token expirado, issuer errado e audience errada.
- Corrigido defeito reproduzido: JWT inválido produzia HTTP 500; o decoder passou a lançar `BadJwtException` e a API responde 401.
- Corrigido defeito reproduzido: registo duplicado produzia HTTP 500; `AuthExceptionHandler` passou a ter precedência sobre o handler genérico e a API responde 409.
- Corrigido o `HttpMessageNotReadableException` para JSON malformado/campos desconhecidos responder 400.

### Scripts, packaging e documentação

- `bootstrap-env.sh` cria `.env` com modo `600`, preserva segredos em execuções repetidas e repara permissões inseguras.
- `rotate-jwt-keys.sh` mantém a chave anterior durante a janela de rotação sem corromper o `.env`.
- Scripts e documentação gerados respeitam o idioma do projecto.
- `README`/`HELP` gerados deixam de pedir `chmod +x mvnw` quando o wrapper já é executável.
- `scripts/package.sh` produz apenas o tarball Linux e o ZIP de código-fonte, verifica extracção, permissões, ficheiros essenciais e ausência de `.env`, e remove artefactos obsoletos.
- Suite JUnit do JInit: 95 testes. Self-test offline: 63 verificações. Aplicações geradas layered (`auth-demo`) e hexagonal (`auth-hex`): 20 testes cada, 40 no total.

### Limitações desta versão

- Docker/PostgreSQL/Redis/Testcontainers e instalação real via SDKMAN não foram executados no ambiente de validação.
- Apenas o perfil layered/H2/JWT/BCrypt foi compilado e testado como aplicação gerada; as outras arquitecturas são cobertas por testes unitários de geração, não por runtime completo.
- `jinit update` continua não implementado.

## 0.4.2-SNAPSHOT — gestão de toolchain e melhoria da experiência de geração

- Adiciona `jinit versions` para consultar versões Java/Spring Boot suportadas e recomendações.
- Adiciona `jinit java current`, `list`, `install` e `pin` com integração SDKMAN por utilizador.
- O assistente distingue Java LTS recomendado, JDK instalado e versão Spring Boot predefinida pelo Initializr.
- Adiciona selecção independente do idioma da documentação gerada (`--project-language`).
- Clarifica que packages, pastas e identificadores técnicos permanecem em inglês por convenção Java.
- Garante placeholders `MessageFormat` na apresentação das versões.
- Traduz o guia Docker de acordo com o idioma da documentação do projecto.
- Reforça o pin SDKMAN para não substituir `.sdkmanrc` existente nem seleccionar JDK não instalado.
- Actualiza documentação, versão do artefacto e testes offline.

## 0.4.1-SNAPSHOT — correcções de segurança e integração

- Corrige a conversão da claim JWT `roles` para authorities Spring Security.
- Serializa a rotação de refresh tokens através de lock pessimista e transacção.
- Revoga refresh tokens de contas desactivadas/removidas.
- Vincula logout à identidade autenticada.
- Adiciona bootstrap de primeiro ADMIN desactivado por padrão.
- Corrige respostas para validação e conflitos de persistência.
- Alinha o TTL comunicado com o TTL real do JWT.
- Torna efectivo o controlo `rehash-on-success`.
- Evita emails sintéticos no modo username-only.
- Torna `jinit add authentication` mais seguro e só altera POM após confirmação.

## 0.4.0-SNAPSHOT

- Introdução de autenticação local JWT, refresh tokens e RBAC.
- Configuração de encoder, identificador e registo.

## 0.3.0-SNAPSHOT

- CLI bilingue, menus numerados, perfis de segurança, Docker, PostgreSQL/H2, Initializr dinâmico, quatro arquitecturas e instalação Linux.
