# Build e verificação — JInit 1.0.0-SNAPSHOT

## Estado da branch

- Branch: `feat/1.0.0`
- Commit validado: `bad98be6add6d548894154f6a7a097c0c5891193`
- Data da CI: 10-12-2026
- Estado: **CI e análise de segurança aprovadas**.
- Ainda não existe release/tag `1.0.0`; esta branch permanece em Snapshot.

## CI multiplataforma

Execução: [CI #48647611816](https://github.com/BleyneAlviza/Jinit/actions/runs/48647611816)

| Sistema | JDK | Suite Maven | Self-test | Empacotamento e instalação |
|---|---:|---:|---:|---|
| Linux x64 | 21 | 166 testes; 0 falhas/erros; 1 ignorado | 67 verificações | PASS |
| Linux x64 | 25 | 166 testes; 0 falhas/erros; 1 ignorado | 67 verificações | PASS |
| Windows x64 | 21 | 166 testes; 0 falhas/erros; 5 ignorados | PASS (CI) | PASS |
| Windows x64 | 25 | 166 testes; 0 falhas/erros; 5 ignorados | PASS (CI) | PASS |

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

O projecto gerado executou `./mvnw clean verify`: **35 testes, 0 falhas, 0 erros e 2 ignorados; BUILD SUCCESS**. Inclui `PaymentIdempotencyTest` (8 testes) e `WebhookIdempotencyTest` (6 testes) emitidos pelo gerador. Isto valida geração, compilação e testes do conjunto integrado de módulos. Não significa que todos os módulos sejam integrações de produção: ver SECURITY-SCOPE.md.

## Análise de segurança

Execução: [Security #48624471006](https://github.com/BleyneAlviza/Jinit/actions/runs/48647611733)

| Controlo | Resultado |
|---|---|
| Gitleaks — secret scanning | PASS |
| CodeQL — SAST | PASS |
| Trivy — dependências/configuração | PASS |
| CycloneDX — geração SBOM | PASS |

A aprovação destas ferramentas não equivale a pentest, auditoria independente ou certificação de segurança.

## Artefactos da CI

Foram publicados quatro artefactos temporários no run de CI acima:
- `jinit-linux-java-21`
- `jinit-linux-java-25`
- `jinit-windows-x64-java-21`
- `jinit-windows-x64-java-25`

Os artefactos estão associados à execução da CI e têm expiração indicada pelo GitHub para 10-03-2027. Não são ainda uma release pública/versionada.

## Limitações e trabalho antes da release

- O workflow `release.yml` já publicou a pré-release `v1.0.0-rc.2` (verificada). A tag `v1.0.0-rc.3` existe, mas a sua Release aguarda reexecução após resolução do billing da conta GitHub (run 48662668327, jobs nunca iniciaram). Não há release/tag estável `1.0.0` publicada.
- A CI não executou `docker compose up`, nem integrou contentores PostgreSQL/Redis reais.
- O teste integrado de todos os módulos compila e testa os contratos gerados, mas não substitui testes de fornecedores externos, protocolos completos ou cenários de produção.
- MFA TOTP, WebAuthn, SSRF, password breach check e field encryption continuam a ter contratos/scaffolds e precisam das integrações descritas em SECURITY-SCOPE.md.
- Payments não inclui gateway real (o ciclo de vida de idempotência, fingerprint, expiração e replay estão implementados e testados no projecto gerado); Webhooks deduplica por fingerprint canónica e rejeita conflitos com 409, mas o processamento/reconciliação de negócio do fornecedor continua por integrar.
- A arquitectura Modular é package-modular num módulo Maven único, não JPMS (ver `docs/MODULAR.md`).
- Actualizador Linux testado em CI contra uma API fake em loopback (`scripts/test-update.sh`, 6 cenários PASS); o actualizador Windows foi apenas validado sintacticamente em CI — a validação manual Windows está em `docs/RC_TESTING_WINDOWS.md`.
- Primeira execução com `test-key` falso nos testes gerados falhou o Gitleaks (falso positivo de entropia); corrigido na fonte com chaves construídas por repetição, sem suppressões.
- Resource Ownership exige aplicação explícita das regras de propriedade em cada caso de uso.
- Não foi realizado pentest independente, DAST ou teste de carga.

## Conclusão

A branch `feat/1.0.0` passou a CI nas quatro combinações Linux/Windows e Java 21/25 e passou os três controlos automatizados de segurança mais geração SBOM. O projecto de integração com todos os módulos também foi gerado, compilado e testado com sucesso.

**Estado correcto: candidata tecnicamente validada pela CI; pré-release `v1.0.0-rc.2` publicada e verificada, `v1.0.0-rc.3` aguarda reexecução do workflow de release (billing); a release estável 1.0.0 só após validação manual Linux (proprietário) e Windows (professor).** A conclusão de produção depende das integrações externas e validações adicionais listadas acima.
