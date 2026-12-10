# Build e verificação — JInit 1.0.0-SNAPSHOT

## Estado da branch

- Branch: `feat/1.0.0`
- Commit validado: `6c1d8129ca850e35d625d005497e569de4ad3317`
- Data da CI: 10-12-2026
- Estado: **CI e análise de segurança aprovadas**.
- Ainda não existe release/tag `1.0.0`; esta branch permanece em Snapshot.

## CI multiplataforma

Execução: [CI #291](https://github.com/BleyneAlviza/Jinit/actions/runs/48544871621)

| Sistema | JDK | Suite Maven | Self-test | Empacotamento e instalação |
|---|---:|---:|---:|---|
| Linux x64 | 21 | 142 testes; 0 falhas/erros; 1 ignorado | 67 verificações | PASS |
| Linux x64 | 25 | 142 testes; 0 falhas/erros; 1 ignorado | 67 verificações | PASS |
| Windows x64 | 21 | 142 testes; 0 falhas/erros; 5 ignorados | 69 verificações | PASS |
| Windows x64 | 25 | 142 testes; 0 falhas/erros; 5 ignorados | 69 verificações | PASS |

Os testes ignorados são condicionais à plataforma/ambiente. Nenhuma combinação apresentou falhas ou erros.

A matriz confirmou:
- suite Maven e compilação do CLI;
- self-test offline;
- validação sintáctica dos instaladores/updaters Bash e PowerShell;
- geração de app-image com runtime Java e smoke test;
- instalação do comando no PATH do utilizador e verificação de execução;
- instalação/desinstalação nos ambientes cobertos pelo workflow;
- criação dos artefactos de distribuição Linux e Windows.

## Projecto Spring Boot gerado com todos os módulos

O job Linux/JDK 21 gerou um projecto Spring Boot com:
- arquitectura Modular;
- Java 21 e Spring Boot 4.2.0;
- H2, autenticação JWT e perfil development;
- componentes estruturais seleccionados;
- todos os módulos opcionais seleccionados;
- pacote adicional Lombok;
- idioma de projecto português.

O projecto gerado executou `./mvnw clean verify`: **21 testes, 0 falhas, 0 erros e 2 ignorados; BUILD SUCCESS**. Isto valida geração, compilação e testes do conjunto integrado de módulos. Não significa que todos os módulos sejam integrações de produção: ver SECURITY-SCOPE.md.

## Análise de segurança

Execução: [Security #113](https://github.com/BleyneAlviza/Jinit/actions/runs/48544871525)

| Controlo | Resultado |
|---|---|
| Gitleaks — secret scanning | PASS |
| CodeQL — SAST | PASS |
| Trivy — dependências/configuração | PASS |
| CycloneDX — geração SBOM | PASS |

A aprovação destas ferramentas não equivale a pentest, auditoria independente ou certificação de segurança.

## Artefactos da CI

Foram publicados quatro artefactos temporários no run #291:
- `jinit-linux-java-21`
- `jinit-linux-java-25`
- `jinit-windows-x64-java-21`
- `jinit-windows-x64-java-25`

Os artefactos estão associados à execução da CI e têm expiração indicada pelo GitHub para 10-03-2027. Não são ainda uma release pública/versionada.

## Limitações e trabalho antes da release

- O workflow `release.yml` ainda não foi executado por tag; não há release/tag 1.0.0 publicada.
- A CI não executou `docker compose up`, nem integrou contentores PostgreSQL/Redis reais.
- O teste integrado de todos os módulos compila e testa os contratos gerados, mas não substitui testes de fornecedores externos, protocolos completos ou cenários de produção.
- MFA TOTP, WebAuthn, SSRF, password breach check e field encryption continuam a ter contratos/scaffolds e precisam das integrações descritas em SECURITY-SCOPE.md.
- Payments não inclui gateway real; Webhooks ainda precisa de processamento/reconciliação de negócio; Idempotency ainda não implementa TTL e replay da resposta.
- Resource Ownership exige aplicação explícita das regras de propriedade em cada caso de uso.
- Não foi realizado pentest independente, DAST ou teste de carga.

## Conclusão

A branch `feat/1.0.0` passou a CI nas quatro combinações Linux/Windows e Java 21/25 e passou os três controlos automatizados de segurança mais geração SBOM. O projecto de integração com todos os módulos também foi gerado, compilado e testado com sucesso.

**Estado correcto: candidata tecnicamente validada pela CI, mas ainda não publicada como release 1.0.0.** A conclusão de produção depende das integrações externas e validações adicionais listadas acima.
