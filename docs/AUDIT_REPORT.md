# Auditoria — JInit 0.5.1-SNAPSHOT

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

- A pipeline CI compila e testa a CLI; não substitui integração real em Docker/PostgreSQL/Redis/Testcontainers, que continua por validar. A checagem PostgreSQL em `doctor` testa apenas a porta TCP.
- Apenas os perfis layered/H2/JWT/BCrypt e hexagonal/H2/JWT/BCrypt foram compilados como aplicações geradas. Clean e Modular têm cobertura de geração, mas continuam sem validação end-to-end completa.
- `jinit java install`/`pin` não foram exercitados com SDKMAN real.
- Access tokens já emitidos continuam válidos até expirarem; não existe denylist de access tokens.
- H2 em memória é apenas para desenvolvimento/testes.
- Migrações versionadas de produção devem ser adicionadas antes de utilização com dados reais.
- MFA, recuperação de password, verificação de email, OAuth2/OIDC e `jinit update` não estão implementados.
- O nome `jinit` ainda não tem clearance legal confirmado.

## Estado

A CI de 0.5.1 foi aprovada no [run #48](https://github.com/BleyneAlviza/Jinit/actions/runs/47771452933): 101 testes JUnit sem falhas/erros/ignorados e 63 verificações offline passaram em JDK 21. O histórico local de 0.5.0 registou 95 testes JUnit e 40 testes em duas aplicações Spring Boot geradas (layered e hexagonal). Docker/PostgreSQL/Redis reais, SDKMAN, validação end-to-end Clean/Modular, SAST/DAST e revisão de segurança independente permanecem fora da cobertura desta CI. O projecto continua a ser uma versão de desenvolvimento; não é certificação de segurança nem aprovação para produção. Consulta `TEST_REPORT.md` para evidência e limitações.
