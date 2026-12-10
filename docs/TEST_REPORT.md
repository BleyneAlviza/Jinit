# Relatório de testes — JInit 1.0.0-SNAPSHOT

## Identificação

- Branch: `feat/1.0.0`
- Commit: `bad98be6add6d548894154f6a7a097c0c5891193`
- Execução CI: [48624471222](https://github.com/BleyneAlviza/Jinit/actions/runs/48647611816)
- Execução Security: [48624471006](https://github.com/BleyneAlviza/Jinit/actions/runs/48647611733)
- Data: 10-12-2026

## 1. Suite do JInit

| Sistema | Runtime | Testes | Falhas | Erros | Ignorados | Resultado |
|---|---:|---:|---:|---:|---:|---|
| Linux x64 | JDK 21 | 166 | 0 | 0 | 1 | PASS |
| Linux x64 | JDK 25 | 166 | 0 | 0 | 1 | PASS |
| Windows x64 | JDK 21 | 166 | 0 | 0 | 5 | PASS |
| Windows x64 | JDK 25 | 166 | 0 | 0 | 5 | PASS |

Os testes ignorados são condicionais ao sistema operativo/ambiente. Todas as quatro execuções terminaram em `BUILD SUCCESS`.

A suite cobre CLI, menus, validação de opções, configuração, catálogo de módulos e dependências, geração, arquitectura, autenticação, localização, cliente/metadados do Initializr, scripts, diagnóstico, empacotamento e validação de segurança.

## 2. Self-test offline

| Sistema | Verificações | Resultado |
|---|---:|---|
| Linux x64, JDK 21 | 67 | PASS |
| Linux x64, JDK 25 | 67 | PASS |
| Windows x64, JDK 21 | 69 | PASS |
| Windows x64, JDK 25 | 69 | PASS |

## 2b. Remediações de segurança 1.0.0 (F1–F6)

| Finding | Evidência |
|---|---|
| F1 timeout de processos | `ProcessRunnerTest` 9/9: sucesso, exit≠0, comando que nunca termina (retorno limitado), flood stdout/stderr/ambos, binário inexistente, interrupção com flag restaurada; `JavaToolchainManager` e `Doctor` migrados para execução limitada |
| F2 idempotência de pagamentos | `PaymentIdempotencyTest` gerado 8/8 num projecto real: sucesso+replay, mesma chave/payload diferente, falha retentável com retry, falha permanente, UNKNOWN reconciliado sem nova cobrança, reserva expirada reclamada, concorrência mesma chave (1 cobrança) e chaves diferentes |
| F3 diagnóstico/Redis | `DoctorRedisSecurityTest` 6/6: password do `.env` do projecto nunca é enviada (AUTH só com credenciais do ambiente), falha de AUTH distinta e sem segredo nas saídas, `.env` malicioso tratado como dados literais |
| F4 symlink traversal | `ProjectScriptGuardTest` 9/9: script válido, symlink interno, symlink para fora, pasta-pai simbólica para fora, `..`, ausente e directório rejeitados; `start` revalida imediatamente antes de executar |
| F5 webhooks | `WebhookIdempotencyTest` gerado 6/6: novo, duplicado exacto, duplicado reformatado (mesmo negócio), mesmo ID/dados diferentes → CONFLICT/409, assinatura inválida → 401, concorrência 8 entregas → 1 registo |
| F6 modular ≠ JPMS | Limitação documentada com evidência em `docs/MODULAR.md`; teste estrutural confirma ausência de `module-info.java` e presença de `SharedKernel` com aviso explícito |

Refactor: `JInit.java` de 1045 para ~570 linhas (extraídos `StartCommand`, `DoctorCommand`, `CreateCommand`); contratos CLI e geração verdes na suite completa.

## 3. Integração de projecto gerado — todos os módulos

Executado no job Linux/JDK 21:
- arquitectura Modular;
- Java 21 / Spring Boot 4.2.0;
- H2, JWT e perfil development;
- componentes estruturais;
- todos os módulos opcionais;
- Lombok como pacote adicional;
- projecto em português.

Resultado do Maven Wrapper no projecto gerado: **35 testes, 0 falhas, 0 erros, 2 ignorados; BUILD SUCCESS** (inclui `PaymentIdempotencyTest` 8/8 e `WebhookIdempotencyTest` 6/6).

A integração confirmou que o projecto completo é gerado, resolve dependências, compila e passa os testes presentes. Os módulos que são apenas contratos/scaffolds continuam explicitamente assinalados em SECURITY-SCOPE.md.

## 4. Instalação e distribuição

Os quatro jobs concluíram:
- build do CLI;
- self-test;
- validação sintáctica dos scripts Bash/PowerShell;
- app-image/runtime e smoke test;
- instalação e verificação do comando no PATH;
- empacotamento Linux/Windows.

Artefactos carregados no run CI:
- `jinit-linux-java-21`
- `jinit-linux-java-25`
- `jinit-windows-x64-java-21`
- `jinit-windows-x64-java-25`

São artefactos de CI com expiração, não uma release publicada.

## 5. Segurança automatizada

| Ferramenta | Verificação | Resultado |
|---|---|---|
| Gitleaks | Segredos no repositório | PASS |
| CodeQL | Análise estática (SAST) | PASS |
| Trivy | Dependências e configuração | PASS |
| CycloneDX | Geração de SBOM | PASS |

## 6. Não testado / fora do alcance desta CI

- Inicialização de Docker Compose e ligações reais a PostgreSQL/Redis.
- Integrações reais de gateways de pagamentos e canais de notificação.
- Processamento de negócio e reconciliação de webhooks.
- Fluxos completos de MFA TOTP e WebAuthn.
- Protecção SSRF completa contra DNS rebinding, IPs privados e redirects.
- Integração real de password breach check e field encryption com KMS/Vault.
- Pentest independente, DAST, fuzzing e testes de carga.
- Validação manual do RC: `docs/RC_TESTING_LINUX.md` (proprietário) e `docs/RC_TESTING_WINDOWS.md` (professor).
- Publicação da release estável 1.0.0 (bloqueada até às duas validações manuais).

## Conclusão

A CI da branch `feat/1.0.0` está aprovada nas quatro combinações de sistema operativo/runtime. A suite do JInit e os self-tests passaram; o projecto gerado com todos os módulos foi compilado e testado; os controlos Gitleaks, CodeQL e Trivy passaram e o SBOM foi gerado.

Este relatório demonstra validação automatizada do estado do commit identificado. Não certifica as integrações ainda não implementadas nem substitui validação independente antes de produção.
