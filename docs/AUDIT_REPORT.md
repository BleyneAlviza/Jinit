# Auditoria — JInit (histórico 0.5.1 e actualização 0.6.0)

## Actualização 0.6.0

- Hexagonal e Clean passaram a isolar modelos de domínio, portas de saída e adaptadores de persistência; o teste estrutural gerado impede imports de JPA/Spring no domínio e da infraestrutura na aplicação.
- O Dockerfile passou a usar `ARG JAVA_VERSION` e imagens compatíveis com Java 17/21/25; Docker com Java 27 é recusado até existir a imagem Maven oficial.
- O guia Docker deixou de mandar a aplicação no host usar o perfil `docker`, que depende dos nomes internos `postgres`/`redis`.
- `doctor` valida Docker CLI, daemon e plugin Compose; a mensagem inglesa de compatibilidade do `javac` foi corrigida para não deixar `{0}` por substituir.
- Validação local: 108 testes JUnit em JDK 21 e 25, 63 verificações de self-test, 224 testes em aplicações geradas e quatro Compose/Dockerfiles validados estaticamente.
- Contentores, PostgreSQL/Redis reais, build de imagens Docker e SDKMAN continuam não executados. A branch `feat/0.6.0` não foi empurrada; não há CI remota desta versão.

## Escopo desta revisão

Esta revisão consolida a estabilização de 0.5.1, mantendo as correcções de segurança anteriores e registando a refatoração interna, a melhoria do diagnóstico de serviços e a integração contínua.

## Melhorias 0.5.0

1. `InitializrClient` com timeouts injectáveis, diagnóstico de erros HTTP e propagação correcta de interrupções.
2. Validação rigorosa de ZIP: directoria central, limites de tamanho/entradas, ZIP64, vazios, duplicados, symlinks, path traversal e nomes inseguros.
3. Cache de metadados tolerante a falhas, com aviso explícito quando são usados dados em cache.
4. Rejeição local de combinações incompatíveis antes de contactar o Initializr; nenhum projecto parcial em caso de falha.
5. `ProjectValidator` e `doctor` ampliado para verificar estrutura, manifesto, permissões, `.env`, JWT, serviços e portas.
6. `doctor --fix` limitado a reparações seguras e idempotentes, sem seguir symlinks nem sair do projecto.
7. Novo `start` com pré-voo, consentimento, Docker Compose opcional e execução do Maven Wrapper.
8. Testes gerados de autorização, registo duplicado, replay/concorrência de refresh tokens e JWT negativo.
9. JWT inválido corrigido de HTTP 500 para 401 através de `BadJwtException`.
10. Registo duplicado corrigido de HTTP 500 para 409 através de precedência do `AuthExceptionHandler`.
11. Empacotamento limitado a um tarball Linux e um ZIP de código-fonte, com verificação de extracção, permissões e ausência de `.env`.
12. Versão do POM, `Brand` e documentação alinhadas em `0.5.0-SNAPSHOT` (histórico da versão anterior).

## Melhorias e correcções 0.5.1

1. Divisão do antigo JInit.java em fachada CLI, ProjectConfigBuilder e SelfTestRunner.
2. Separação de templates de autenticação, modelos/DTOs, fluxo, documentação, JWT, rate limiting e configuração de projecto.
3. Compatibilidade de Java corrigida para Spring Boot 3.x/4.x (mínimo 17); Boot 2.x mantém mínimo 8.
4. Doctor compara o compilador activo com o Java-alvo e respeita exit code/timeout de processos externos.
5. Redis validado por PING/PONG e autenticação configurada; PostgreSQL reportado explicitamente como verificação de porta TCP.
6. start espera até 60 segundos pelos serviços requeridos depois do Compose.
7. .env e .env.* ignorados no repositório, preservando .env.example.
8. CI adicionada para JDK 21, Maven verify e autoteste offline.

## Correcções de segurança retidas

- Mapeamento explícito da claim JWT `roles` para authorities Spring Security.
- Rotação de refresh tokens com lock pessimista e transacção.
- Revogação de refresh tokens em contas desactivadas/removidas.
- Logout vinculado ao utilizador autenticado.
- Bootstrap administrativo opt-in, sem credenciais hardcoded.
- Tratamento de validação e conflitos sem expor detalhes de base de dados.
- TTL comunicado alinhado com a emissão JWT.
- `rehash-on-success` aplicado em runtime.
- `jinit add authentication` com preflight de conflitos, protecção de symlinks e rollback.
- Segredos gerados localmente, `.env` com modo `600` e ausência de segredos nos pacotes.

## Limitações conhecidas

- A validação de 0.6.0 é local; a branch não foi empurrada e não substitui integração real em Docker/PostgreSQL/Redis/Testcontainers. A checagem PostgreSQL em `doctor` testa apenas a porta TCP.
- As quatro arquitecturas foram compiladas nas matrizes Java 17, 21 e 25; Layered, Hexagonal, Clean e Modular arrancaram em Java 21 (com e sem JWT). A execução dentro de contentores Docker não foi feita.
- `jinit java install`/`pin` não foram exercitados com SDKMAN real.
- Access tokens já emitidos continuam válidos até expirarem; não existe denylist de access tokens.
- H2 em memória é apenas para desenvolvimento/testes.
- Migrações versionadas de produção devem ser adicionadas antes de utilização com dados reais.
- MFA, recuperação de password, verificação de email, OAuth2/OIDC e `jinit update` não estão implementados.
- O nome `jinit` ainda não tem clearance legal confirmado.

## Estado

A CI histórica de 0.5.2 ([run #61](https://github.com/BleyneAlviza/Jinit/actions/runs/48142213631)) passou 104 testes JUnit em JDK 21 e 25, mas não cobre a 0.6.0. A validação local de 0.6.0 registou 108 testes JUnit, 63 verificações offline e 224 testes em aplicações geradas; as quatro arquitecturas arrancaram em Java 21. Docker/PostgreSQL/Redis reais, build/run de contentores, SDKMAN, Java 27, SAST/DAST e revisão de segurança independente permanecem fora da cobertura. O projecto continua a ser uma versão de desenvolvimento; não é certificação de segurança nem aprovação para produção. Consulta `TEST_REPORT.md` para evidência e limitações.
