# Hardening de produção — JInit

**Branch:** \`fix/1.0.0-production-hardening-20261213\`  
**Base:** \`feat/1.0.0\`  
**Commit de referência:** \`243ff78dd82685931b86ad8b16bfa9bb8c5df74a\`  
**CI:** [run 49155559923](https://github.com/BleyneAlviza/Jinit/actions/runs/49155559923)  
**Segurança:** [run 49155559920](https://github.com/BleyneAlviza/Jinit/actions/runs/49155559920)

Esta branch aplica a remediação dos seis pontos adicionais da revisão. Não altera \`main\`, não publica uma release e não declara a aplicação gerada automaticamente pronta para produção.

## Alterações

### 1. Timeouts no \`start\`

- A verificação de \`docker compose version\` usa \`ProcessRunner\` com limite de 10 segundos.
- O bootstrap do \`.env\` tem limite de 90 segundos.
- \`docker compose up -d\` tem limite de 180 segundos.
- A espera dos serviços mantém o limite explícito de 60 segundos.
- O arranque do Maven tem limite de 10 minutos para atingir a mensagem de readiness da aplicação. Depois de a aplicação arrancar, o comando mantém-se ligado até terminar ou receber interrupção, como esperado num servidor de desenvolvimento.
- Os scripts passam a ser executados a partir de snapshots privados, em vez do caminho controlado pelo projecto.

### 2. Mitigação de TOCTOU

\`ProjectScriptGuard.snapshotInside\` valida o caminho, copia o ficheiro para uma pasta temporária privada, usa abertura sem seguir o link simbólico final e compara identidade/metadados antes e depois da cópia. A execução usa o snapshot, não volta a abrir o caminho do projecto.

Os testes confirmam que alterar o ficheiro original depois da cópia não altera o snapshot e que um link para fora do projecto é rejeitado.

A verificação reduz substancialmente a janela entre validação e execução. A API NIO portátil não oferece um mecanismo uniforme para fixar, de forma atómica, todos os directórios ancestrais em Linux e Windows; por isso, a corrida durante a própria criação do snapshot continua a ser uma mitigação por identidade/metadados, não uma garantia formal do sistema operativo.

### 3. Limite real do corpo do webhook

O controlador gerado limita o corpo HTTP a **1 000 000 bytes**, não apenas a string usada na canonicalização.

- Rejeita imediatamente um \`Content-Length\` superior ao limite.
- Também conta os bytes durante a leitura, cobrindo pedidos sem tamanho declarado/chunked.
- Devolve HTTP 413 antes da verificação HMAC e antes de persistir o evento.
- Rejeita UTF-8 inválido.

Os testes do projecto gerado cobrem corpos excessivos com e sem \`Content-Length\`.

### 4. Hosts do \`doctor\`

As verificações Redis e PostgreSQL/MySQL passam a obter host, porta e URL de ligação apenas do ambiente do processo JInit. O \`.env\` do projecto deixa de poder escolher o destino de rede usado pelo diagnóstico.

Os testes usam endereços deliberadamente diferentes no \`.env\` e no ambiente confiável e confirmam que só o destino confiável recebe a ligação.

### 5. Origem de downloads no updater Windows e Linux

Os dois actualizadores validam os URLs dos assets antes de descarregar:

- HTTPS;
- host exacto \`github.com\`;
- porta 443;
- sem userinfo, query string ou fragmento;
- caminho de release sob \`/BleyneAlviza/Jinit/releases/download/\`.

O updater Linux mantém uma excepção limitada a loopback apenas para o seu harness de testes. O updater Windows tem um harness PowerShell próprio com testes para hostname parecido, userinfo, HTTP, query/fragmento, caminho de outro repositório e porta inesperada.

### 6. Terminação de processos descendentes

\`ProcessRunner\` passa a recolher os \`ProcessHandle\` dos descendentes, tenta terminação graciosa e depois forçada, volta a descobrir descendentes enquanto a raiz permanece activa e confirma se os processos observados terminaram.

Se algum processo observado continuar vivo, o resultado passa a \`TERMINATION_FAILED\`; o chamador não recebe um falso resultado de timeout normal. O teste cria um processo descendente real e confirma que não continua activo depois do timeout.

**Limite conhecido:** \`ProcessHandle\` não é um grupo de processos nem um Windows Job Object. Um processo hostil que crie um novo descendente precisamente depois da última enumeração pode escapar à fotografia de descendentes. A implementação melhora a terminação e torna falhas observadas explícitas, mas não constitui uma garantia atómica contra todo o tipo de fork/race do sistema operativo. Para essa garantia mais forte, será necessário isolamento nativo por grupos de processos POSIX e Job Objects no Windows.

## Evidência de validação

Na CI do commit de referência:

| Plataforma / JDK | Suite JInit | Resultado |
|---|---:|---|
| Linux / 21 | 170 testes, 0 falhas, 0 erros, 1 ignorado | PASS |
| Linux / 25 | 170 testes, 0 falhas, 0 erros, 1 ignorado | PASS |
| Windows / 21 | 170 testes, 0 falhas, 0 erros, 5 ignorados | PASS |
| Windows / 25 | 170 testes, 0 falhas, 0 erros, 5 ignorados | PASS |

A CI também confirmou:

- \`ProcessRunnerTest\`: 10/10 em Linux e Windows.
- \`ProjectScriptGuardTest\`: 11/11.
- \`DoctorTest\`: 9 testes, sem falhas nem erros.
- \`DoctorRedisSecurityTest\`: 6/6.
- Projecto Spring Boot gerado com todos os módulos: **37 testes, 0 falhas, 0 erros, 2 ignorados**; inclui \`WebhookIdempotencyTest\` 8/8 e \`PaymentIdempotencyTest\` 8/8.
- Updater Linux: 8 verificações PASS.
- Updater Windows: 8 verificações de URL PASS.
- Build, self-test, empacotamento e instalação/desinstalação nos quatro jobs: PASS.

Na execução de segurança, Gitleaks e Trivy concluíram com sucesso. O CodeQL concluiu as etapas de compilação e análise com sucesso; a finalização do job deve ser confirmada no run antes de considerar a execução totalmente fechada.

## O que ainda impede uma declaração de produção

1. A terminação de descendentes ainda não é isolamento nativo atómico, como descrito no ponto 6.
2. A CI não executa um arranque real de \`jinit start\` com Docker Compose e serviços PostgreSQL/Redis em Linux e Windows.
3. Continua necessária a validação manual do fluxo \`start\` no Windows e no Linux, incluindo interrupção pelo utilizador.
4. Integrações reais de pagamento, reconciliação de negócio dos webhooks e outros módulos explicitamente classificados como scaffolds continuam fora do âmbito desta branch.
5. Não foi feito pentest independente, fuzzing abrangente ou teste de carga.

**Conclusão:** os seis pontos foram tratados no código desta branch e a matriz principal Linux/Windows × Java 21/25 passou. O ponto de terminação de processos descendentes está significativamente reforçado, mas mantém a limitação de não usar isolamento nativo de processos. Esta branch é uma candidata de hardening validada por CI, não uma declaração de produção certificada.
