# jinit — Inicializador seguro de projectos Spring Boot

**Versão 1.0.0-SNAPSHOT** — CLI Java que consulta o Spring Initializr e gera projectos Spring Boot com arquitectura, segurança, base de dados e Docker configuráveis.

Princípio: **Seguro por omissão. Configurável por desenho. Fácil de entender.**

## O que existe

| Capacidade | Estado |
|---|---|
| Spring Initializr | Metadados oficiais, catálogo de dependências por versão Boot e geração ZIP |
| Idioma da CLI | Português e inglês, preferência persistida |
| Idioma do projecto | Português ou inglês para README, guias e instruções geradas |
| Gestão de Java | Detecta JDK local, lista versões, instala via SDKMAN e fixa versão por projecto |
| Versões Spring Boot | Consulta versões suportadas e predefinição recomendada pelo Initializr |
| Arquitecturas | Layered, Hexagonal, Clean e Modular |
| Perfis de segurança | Development, Standard, Strict e Custom |
| Base de dados | PostgreSQL, MySQL, H2 e nenhuma |
| Docker | Compose, Dockerfile com Java alinhado, `.dockerignore`, `.env.example` e perfil Docker |
| Autenticação | Registo, login, JWT, refresh-token rotativo, logout e RBAC básico |
| Diagnóstico e arranque | `doctor`, `doctor --fix`, `verify`, `start` e `self-test` |
| Personalização modular | Componentes e módulos funcionais com resolução de dependências e pré-requisitos |
| Supply Chain Security | Gitleaks, CodeQL, Trivy, SBOM CycloneDX e Dependabot opcionais nos projectos gerados |
| Instalação e actualização | App-image Linux/Windows com runtime, instalação no PATH e actualizador por GitHub Release |

MFA TOTP e WebAuthn geram contratos iniciais, não uma implementação completa do protocolo. Account Recovery gera tokens fortes, hash e consumo único, mas não inclui a entrega por email/SMS nem a alteração final da password. OAuth2/OIDC e verificação de email não estão incluídos. `jinit update` actualiza a instalação a partir da última GitHub Release.

## Requisitos

- Para compilar o JInit a partir do código-fonte: JDK 21 ou superior.
- Para executar directamente um JAR pré-compilado: runtime Java 21+; as instalações app-image Linux/Windows incluem runtime.
- As app-images Linux e Windows criadas por `jpackage` incluem o seu próprio runtime; não exigem Java instalado no anfitrião.
- Para gerar projectos: acesso à Internet para `start.spring.io`.
- Para compilar o projecto gerado: o JDK seleccionado e acesso ao Maven Central.
- Docker é opcional. Redis, PostgreSQL e MySQL podem ser executados fora do Docker, se escolhidos.
- Para instalar outras versões de Java pelo JInit, instala primeiro o SDKMAN (uma vez): <https://sdkman.io/install/>.

## Compilar e executar a CLI

```bash
./scripts/build.sh
java -jar dist/jinit.jar --version
java -jar dist/jinit.jar --help
java -jar dist/jinit.jar self-test
```

Para usar globalmente no Ubuntu:

```bash
./scripts/install.sh
export PATH="$HOME/.local/bin:$PATH"
jinit --version
```

O instalador Linux copia a app-image com runtime incluído para `~/.local/lib/jinit/app`; depois da instalação não precisas de Java separado no PATH.

## Consultar versões Java e Spring Boot

```bash
jinit versions
jinit java current
jinit java list
```

`jinit versions` consulta o catálogo oficial do Spring Initializr. A recomendação Java é a versão LTS mais recente que também é suportada pelo catálogo do Initializr. O JDK já instalado é identificado separadamente; quando for compatível, será o valor predefinido do assistente para evitar uma instalação desnecessária.

`jinit java list` mostra JDKs detectados e, se SDKMAN estiver instalado, o catálogo remoto de candidatos. Usa o identificador exacto do SDKMAN, por exemplo `25-tem` (confirma sempre com `jinit java list`):

```bash
jinit java install 25-tem
jinit java pin 25-tem .
```

A instalação é por utilizador através do SDKMAN; não executa `sudo` nem substitui o Java do sistema. `pin` cria `.sdkmanrc` no projecto. Dentro da pasta do projecto, executa `sdk env` para activar o JDK fixado. O JInit não consegue alterar o ambiente do terminal pai automaticamente.

## Criar um projecto

```bash
jinit --lang pt create
```

O assistente apresenta Java e Spring Boot suportados, assinala a recomendação e indica o JDK instalado. Podes escolher outra versão compatível. O idioma da interface (`--lang`) é independente do idioma do código e da documentação (`--project-language`). Em projectos `pt`, os métodos próprios do JInit e os comentários dos scaffolds são gerados em português; em `en`, em inglês. Packages, pastas, classes, nomes de módulos, opções e atributos de segurança permanecem em inglês. Métodos exigidos por Java/Spring/JPA e contratos de bibliotecas também permanecem em inglês para preservar compatibilidade.

Exemplo não interactivo:

```bash
jinit --lang pt create --non-interactive --name api \
  --package ao.demo.api --java 21 --spring-boot 4.2.0 \
  --project-language pt --architecture modular --db h2 \
  --docker false --security-profile development --authentication jwt \\
  --components controller,service,repository,dto,entity \\
  --modules payments,audit
```

### Componentes e módulos seleccionáveis

A arquitectura (Layered, Hexagonal, Clean ou Modular) define a organização geral. Separadamente, escolhes as peças que queres gerar: `controller`, `service`, `repository`, `entity`, `dto`, `mapper`, `exception` e `configuration`.

Também podes escolher módulos funcionais: `payments`, `webhooks`, `idempotency`, `notifications`, `audit`, `secure-uploads`, `mfa-totp`, `webauthn`, `ssrf-protection`, `password-breach-check`, `field-encryption`, `observability`, `account-recovery`, `resource-ownership` e `supply-chain-security`. O JInit acrescenta dependências e pré-requisitos conhecidos, valida as escolhas e regista-as em `jinit-manifest.json`. Por exemplo, `payments` activa automaticamente `webhooks` e `idempotency`, exige uma base de dados e acrescenta JPA.

As escolhas podem ser passadas no modo não interactivo com `--components` e `--modules`, usando IDs separados por vírgulas. Os termos técnicos dos módulos e os atributos de segurança permanecem em inglês.

**Limites importantes:** os módulos de pagamentos, WebAuthn, MFA, uploads, SSRF, cifragem e verificação de passwords expostas incluem scaffolds/contratos iniciais. Não substituem a integração e validação do fornecedor, o armazenamento atómico, o antivírus, o KMS ou a implementação completa do protocolo. O gateway de pagamento gerado falha de forma segura até ser configurado; nunca declara uma cobrança como concluída por omissão.

Confirma a versão Spring Boot disponível em `jinit versions`; não assumes que a versão do exemplo continuará a ser a predefinição no futuro.

## Validar e arrancar

```bash
jinit doctor ./api
jinit doctor --fix ./api
jinit start ./api --dry-run
jinit start ./api --yes
```

`doctor` verifica o JDK, `mvnw`, permissões dos scripts, `.env`, coerência do manifesto, perfil de segurança, CLI/daemon/Compose Docker, Redis, PostgreSQL/MySQL e portas. `doctor --fix` aplica apenas reparações seguras: torna scripts conhecidos executáveis e repõe `.env` com permissões `600`; não segue symlinks nem altera ficheiros fora do projecto.

`start` valida o projecto, cria `.env` com consentimento, arranca `docker compose up -d` quando os serviços são necessários e executa o Maven Wrapper. No Windows usa `jinit start .`; não precisas de invocar `mvnw.cmd` manualmente. Usa `--dry-run` para ver o plano sem alterar nada e `--no-docker` quando os serviços externos já estiverem disponíveis.

```bash
./scripts/test.sh
./scripts/package.sh
```

O JInit torna `mvnw` executável quando extrai o Starter ZIP. Se copiares o projecto por um meio que perca permissões Unix, executa `chmod +x mvnw scripts/*.sh` uma vez.

## Pacotes de distribuição

A fase de empacotamento disponibiliza três artefactos de plataforma/código-fonte:

- `jinit-0.7.0-SNAPSHOT-linux.tar.gz` — app-image Linux com runtime Java incluído;
- `jinit-0.7.0-SNAPSHOT-windows-x64.zip` — app-image Windows x64 com `jinit.exe` e runtime Java incluído;
- `jinit-0.7.0-SNAPSHOT-source.zip` — código-fonte completo, scripts e documentação.

No Linux, extrai e executa:

```bash
tar -xzf jinit-0.7.0-SNAPSHOT-linux.tar.gz
./jinit/bin/jinit --version
```

No Windows, usa `scripts/package-windows.ps1` para criar a app-image e `scripts/install.ps1` para instalar o comando global `jinit` no PATH do utilizador. O ZIP, por si só, contém o executável e o runtime; o script configura a instalação.

O empacotamento valida a extração, o launcher, os ficheiros essenciais e a ausência de `.env` nos artefactos. Os pacotes são específicos do sistema operativo e arquitectura em que foram construídos.

## Validação de base herdada da 0.6.0

**Nota:** os resultados abaixo pertencem à validação local da 0.6.0-SNAPSHOT e não representam a aprovação completa da 0.7.0. Para o estado actual da fase 7, consulta `docs/BUILD-STATUS.md` e a CI da branch `feat/0.7.0`.

- CLI JInit: **108 testes JUnit, 0 falhas, 0 erros e 0 ignorados** em JDK 21.0.13.1 e Zulu JDK 25.0.1; `BUILD SUCCESS` nos dois runtimes.
- Self-test offline: **63 verificações passaram** em JDK 21 e JDK 25; o JInit continua compilado com `--release 21`.
- Arquitecturas Java 21 (sem autenticação, H2): Layered, Hexagonal, Clean e Modular, **7 testes em cada (28 no total)**; as quatro compilaram, arrancaram, responderam 200 em `/actuator/health` e encerraram graciosamente.
- Java 17: as quatro arquitecturas passaram `./mvnw clean verify` com **7 testes cada (28)**, usando OpenJDK 17.0.21.1.
- Java 25 + Docker/PostgreSQL/Redis/JWT: as quatro arquitecturas passaram `clean verify` com **21 testes cada (84)**, usando Zulu JDK 25.0.1. Os contentores não foram iniciados.
- Autenticação Java 21: as quatro arquitecturas passaram **21 testes cada (84)**; as quatro arrancaram e responderam a registo, login, `/api/auth/me` e refresh com 200, e `/api/admin/ping` com 403 para `ROLE_USER`.
- Docker: quatro `compose.yaml` analisados estaticamente (YAML, serviços, healthchecks, portas loopback, volumes e segredos obrigatórios); os Dockerfiles usam `ARG JAVA_VERSION` igual ao projecto. `jinit doctor` confirmou Docker **29.1.3** e Docker Compose **v5.5.1**, com daemon acessível. As imagens Maven/Temurin 17, 21 e 25 existem no Docker Hub.
- Empacotamento da 0.6.0: `scripts/package.sh` produzia artefactos Linux e código-fonte; a distribuição Windows foi adicionada na 0.7.0.

Não executado / bloqueado: `docker compose up`, criação de contentores, ligação real a PostgreSQL/Redis, `docker compose config` pela CLI (o harness bloqueia comandos Docker directos; a configuração foi validada com parser YAML) e SDKMAN real. Java 27 não foi compilado; a geração Docker para Java 27 é recusada porque ainda não existe a imagem Maven oficial correspondente.

Histórico: a CI de 0.5.2 ([run #61](https://github.com/BleyneAlviza/Jinit/actions/runs/48142213631)) passou **104 testes** em JDK 21 e 25. Essa execução não cobre a 0.6.0, que ainda não foi empurrada.

## Segurança

Nunca partilhes nem comites `.env`. Usa `.env.example` como modelo e executa `./scripts/bootstrap-env.sh` para criar segredos locais. Para projectos com perfil Standard/Strict e rate limit Redis, Redis tem de estar acessível; se Docker não for gerado, configura um Redis externo. `docker compose up -d` inicia apenas os serviços de apoio; a aplicação no host usa `localhost`, enquanto `SPRING_PROFILES_ACTIVE=docker` só deve ser usado dentro da rede do Compose.

H2 em memória é adequado para desenvolvimento/testes: os dados desaparecem quando a aplicação pára. Não o trates como armazenamento de produção.

## Idioma e convenções

A interface da CLI pode estar em português ou inglês. A documentação do projecto gerado tem uma escolha separada. Identificadores de código (`config`, `modules`, `authentication`, nomes de classes e packages) ficam em inglês para consistência com ecossistema Java/Spring e ferramentas de build. O idioma não altera os nomes técnicos.

## Documentação

Consulta `docs/CLI_GUIDE.md`, `docs/INITIALIZR_API.md`, `docs/INSTALLATION.md`, `docs/TOOLCHAIN.md`, `docs/I18N.md`, `docs/AUTHENTICATION.md`, `docs/SECURITY_CONFIGURATION.md`, `docs/ARCHITECTURE.md`, `docs/TEST_REPORT.md` e `docs/AUDIT_REPORT.md`.

Licença MIT. As aplicações geradas permanecem sujeitas às licenças das respectivas dependências.

 
## Base de dados, Docker e segurança na 0.7.0

- Bases de dados disponíveis: PostgreSQL, MySQL, H2 ou nenhuma (sem autenticação local).
- Docker activado: configuração principal em `application.yml` e infraestrutura em `compose.yaml`.
- Docker desactivado: configuração principal em `application.properties`; prepara PostgreSQL/MySQL/Redis externamente.
- A autenticação JWT local passa a estar activa por omissão. Usa `--authentication none` apenas quando pretendes integrar um provedor de identidade externo ou não gerar autenticação.
- O primeiro administrador não é criado com credenciais predefinidas. O bootstrap de administrador continua explícito e exige segredos fornecidos pelo operador.

## Instalação no Windows

Requer JDK 21+ para construir o pacote. No PowerShell, na raiz do repositório:

```powershell
.\scripts\package-windows.ps1
.\scripts\install.ps1
jinit --version
```

O pacote Windows x64 inclui um runtime Java próprio. A instalação é por utilizador em `%LOCALAPPDATA%\Programs\JInit` e adiciona o comando `jinit` ao PATH do utilizador. Abre um novo terminal depois da instalação. Para remover: `pwsh -File .\scripts\uninstall.ps1`.
