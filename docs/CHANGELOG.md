# Changelog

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
