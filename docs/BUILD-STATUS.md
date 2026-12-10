# Build e verificação — JInit 0.7.0-SNAPSHOT

## Estado actual

A branch de trabalho é feat/0.7.0, criada a partir da feat/0.6.0 (commit 545d58b).

### CI verificada

A execução da CI no commit 055f6ef (10-12-2026) concluiu com sucesso as quatro combinações:

| Sistema | JDK | Suite Maven | Self-test | Pacote | Instalação global |
|---|---:|---|---|---|---|
| Linux x64 | 21 | PASS — 114 testes, 0 falhas/erros | PASS — 67 verificações | app-image com runtime | PASS |
| Linux x64 | 25 | PASS — 114 testes, 0 falhas/erros | PASS — 67 verificações | app-image com runtime | PASS |
| Windows x64 | 21 | PASS — 114 testes, 0 falhas/erros | PASS — 69 verificações | ZIP com jinit.exe e runtime | PASS |
| Windows x64 | 25 | PASS — 114 testes, 0 falhas/erros | PASS — 69 verificações | ZIP com jinit.exe e runtime | PASS |

Alguns testes são condicionais à plataforma e aparecem como ignorados quando não podem ser executados naquele sistema. Não houve falhas nem erros na matriz.

A CI confirmou:
- compilação Maven e build autónomo;
- geração e extracção da app-image Linux;
- geração do ZIP Windows e execução de jinit.exe --version;
- instalação do comando jinit no PATH de utilizador nos dois sistemas;
- execução do self-test e testes de scripts PowerShell;
- teste Windows para confirmar que o ZIP de partilha preserva .env.example e exclui .env, .env.local e .env.production.

A execução 48525891711 acrescenta uma verificação explícita do desinstalador Linux, confirmando a remoção do comando e da app-image. O resultado dessa execução deve ser consultado antes de fechar a fase.

### Alterações da fase 0.7

- MySQL acrescentado ao catálogo de bases de dados e às dependências geradas.
- Com Docker: application.yml e compose.yaml; sem Docker: application.properties.
- Configuração de MySQL + Redis no perfil Docker corrigida para não duplicar a raiz YAML spring.
- Instaladores Linux e Windows colocam jinit no PATH do utilizador.
- As app-images Linux e Windows incluem runtime Java.
- O ZIP de projecto gerado no Windows exclui ficheiros de segredos .env* excepto .env.example.
- Matriz OWASP e documentação de segurança alinhadas com o código realmente gerado.

## Cobertura herdada da 0.6.0

A documentação da 0.6.0 regista 224 testes em projectos gerados, distribuídos pelas quatro arquitecturas e pelas matrizes Java 17/21/25. Esses resultados são validação histórica local e não foram repetidos integralmente pela CI da 0.7.0.

## Limitações e trabalho ainda aberto

- A CI valida geração e empacotamento Docker; não executa docker compose up nem testa ligações reais a PostgreSQL, MySQL ou Redis.
- O workflow release.yml foi actualizado para empacotar Linux e Windows, mas ainda não foi executado por tag ou workflow_dispatch; os artefactos da matriz CI estão disponíveis no próprio run.
- O menu interactivo continua numerado. Navegação por setas e checkboxes de multi-selecção ainda não foram implementadas.
- MFA, recuperação de password, verificação de email e OAuth2/OIDC para login continuam fora do âmbito.
- Ainda não existe gate automático de CVE/SCA, SBOM, SAST/DAST ou pentest independente.
- Não existe certificação de segurança nem garantia de ausência de vulnerabilidades.

A baseline de segurança reduz omissões frequentes, mas o programador continua responsável pela autorização das regras de negócio, pela configuração de produção, pelo frontend e pela infraestrutura. Ver OWASP-COVERAGE.md e SECURITY-SCOPE.md.
