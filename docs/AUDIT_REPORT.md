# Auditoria — JInit 0.5.0-SNAPSHOT

## Escopo desta revisão

Esta revisão consolida a evolução de robustez de geração, diagnóstico, empacotamento e testes de autenticação de 0.5.0, mantendo as correcções de segurança de 0.4.1/0.4.2.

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
12. Versão do POM, `Brand` e documentação alinhadas em `0.5.0-SNAPSHOT`.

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

- Docker/PostgreSQL/Redis/Testcontainers não foram executados neste ambiente; a integração real permanece por validar.
- Apenas o perfil layered/H2/JWT/BCrypt foi compilado como aplicação gerada. As outras arquitecturas têm cobertura de geração, não de runtime completo.
- `jinit java install`/`pin` não foram exercitados com SDKMAN real.
- Access tokens já emitidos continuam válidos até expirarem; não existe denylist de access tokens.
- H2 em memória é apenas para desenvolvimento/testes.
- Migrações versionadas de produção devem ser adicionadas antes de utilização com dados reais.
- MFA, recuperação de password, verificação de email, OAuth2/OIDC e `jinit update` não estão implementados.
- O nome `jinit` ainda não tem clearance legal confirmado.

## Estado

A CLI 0.5.0-SNAPSHOT compila com JDK 21, passa 95 testes JUnit, 63 verificações offline e 40 testes em duas aplicações Spring Boot geradas (layered e hexagonal). O empacotamento de dois artefactos foi verificado. O projecto continua a ser uma versão de desenvolvimento para validação; não é certificação de segurança nem aprovação para produção. Consulta `TEST_REPORT.md` para evidência e bloqueios.
