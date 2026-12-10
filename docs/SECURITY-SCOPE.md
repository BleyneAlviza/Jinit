# Escopo de segurança — JInit 1.0.0-SNAPSHOT

## Objectivo

O JInit fornece uma baseline de segurança reutilizável para APIs Spring Boot e permite acrescentar módulos de segurança e negócio conforme as necessidades do projecto. A baseline é gerada como código normal, pode ser inspeccionada/configurada pelo programador e vem acompanhada por testes e documentação.

**Não é certificação, auditoria independente ou garantia de que qualquer aplicação gerada está livre de vulnerabilidades.** A segurança final depende também das regras de negócio, dos dados, frontend, infra-estrutura e operação adicionados ao projecto.

## Baseline gerada

Quando a autenticação JWT está seleccionada:

- Registo, login, refresh, logout e endpoint do utilizador autenticado.
- Password encoder configurável: BCrypt ou Argon2id. Só hashes são armazenados; passwords em texto simples não são persistidas.
- Access tokens HS512 com validação de assinatura, algoritmo, KID, issuer, audience e claims temporais.
- Refresh tokens opacos com 256 bits aleatórios; a base de dados guarda SHA-256, não o valor original. A rotação é de utilização única, com detecção de reutilização e revogação da família.
- Autorização por omissão para rotas privadas, method security, rota administrativa e registo público desactivado por omissão.
- Bootstrap administrativo opt-in, sem password predefinida.
- Auditoria estruturada para registo, login, refresh, reutilização, logout e negação de autorização, sem registar tokens, hashes de password ou corpos dos pedidos.

A baseline comum também gera:

- CORS com allowlist explícita e credenciais desactivadas.
- Cabeçalhos de segurança, incluindo CSP, HSTS, X-Content-Type-Options, protecção contra framing, Referrer-Policy e Permissions-Policy.
- Validação Bean Validation nos DTOs gerados, limites de tamanho/campo e rejeição de propriedades JSON desconhecidas.
- Respostas Problem Details sem stack traces, mensagens de excepção ou detalhes SQL expostos ao cliente.
- Rate limiting configurável; quando Redis é seleccionado, usa scripts Lua atómicos e bloqueio temporário por IP. O comportamento padrão de falha é fail-closed.
- Bootstrap local de segredos, .env ignorado pelo Git, ACL restrita no Windows, permissões POSIX 600 no Unix e scripts de rotação de chaves JWT.
- Testes gerados para autenticação, autorização negativa, casos JWT inválidos, rotação/reutilização de refresh tokens e estrutura de segurança.

## Módulos seleccionáveis

A selecção dos módulos é independente da arquitectura e dos componentes estruturais. O resolvedor acrescenta pré-requisitos e dependências conhecidas; as limitações de cada módulo têm de ser respeitadas.

| Módulo | O que é gerado | Limite que permanece |
|---|---|---|
| Payments | Controller e service protegidos por autenticação; exige DB; exige Idempotency-Key; ciclo de vida de reserva com estado (IN_PROGRESS/SUCCEEDED/RETRYABLE_FAILURE/PERMANENT_FAILURE/UNKNOWN), fingerprint SHA-256 do pedido, expiração e chave estável do fornecedor; UNKNOWN é reconciliado, nunca recarregado às cegas; gateway predefinido falha de forma segura | Não inclui adapter real de AppyPay/Multicaixa Express/outro fornecedor, confirmação server-to-server nem retenção/limpeza operacional das reservas expiradas. Não declarar uma cobrança como paga sem confirmação do fornecedor |
| Webhooks | Quando seleccionado, abre /api/webhooks/**; valida HMAC-SHA256 com comparação constante e timestamp dentro de 5 minutos; exige ID do evento; persiste ID e hash do payload numa tabela com chave única | O formato da assinatura deve ser confirmado com o fornecedor. O processamento do evento, reconciliação e efeitos de negócio exigem implementação. A rota é pública por necessidade operacional, mas só aceita eventos autenticados por HMAC |
| Idempotency | Validação de namespace/chave, SHA-256 namespaced, inserção única atómica, fingerprint do pedido, TTL da reserva, transições condicionais atómicas e replay da resposta SUCCEEDED, sem persistir a chave original | A retenção/limpeza de longo prazo das reservas é operacional (definir pelo fornecedor); a unicidade perante o fornecedor depende de o adapter reenviar a chave estável |
| Account Recovery | Token aleatório forte, hash SHA-256, consumo de utilização única e armazenamento persistente | Não entrega por email/SMS, não verifica canal externo e não efectua a alteração de password final; exige workflow adicional e proteção contra abuso |
| Resource Ownership | Contrato/política e checklist de autorização por propriedade do recurso | Um contrato não impede IDOR por si só. O programador tem de carregar o proprietário da base de dados e aplicar a política em cada endpoint/caso de uso |
| Notifications | Interface de canal e adapter de desenvolvimento para desacoplar entrega | SMTP, WhatsApp, SMS e outros fornecedores exigem adapters, credenciais e testes reais |
| Audit | Contrato e adapter de eventos estruturados com redacção de campos sensíveis | Retenção, imutabilidade, alertas e exportação para SIEM/central log exigem infraestrutura adicional |
| Secure Uploads | Contrato de política para limites/tipos de upload | Acrescentar MIME por conteúdo, armazenamento fora do webroot, nomes aleatórios, antivírus/quarentena, autorização e limites reais |
| MFA TOTP | Interfaces/contratos iniciais | Não implementa provisionamento completo, verificação RFC 6238, anti-replay, recovery codes nem enforcement. Não é MFA pronto para produção |
| WebAuthn | Modelos de credencial e contrato de armazenamento temporário de challenge | Não implementa ceremony completa, verificação de origem/RP ID, assinatura, attestation, anti-replay e integração com biblioteca FIDO validada |
| SSRF Protection | Política inicial de host allowlist | Uma allowlist de hostname não bloqueia DNS rebinding, IPs privados, IPv6 mapeado, redirects ou mudanças DNS. Resolver/validar todos os IPs e redirects antes de produção |
| Password Breach Check | Interface de integração | Escolher fornecedor validado, usar API privacy-preserving e nunca enviar/registar passwords em claro |
| Field Encryption | Interface de cifragem de campo | Implementar AEAD, envelope encryption, KMS/Vault, gestão/rotação de chaves e migração. Nunca guardar chaves no código ou application.yml |
| Observability | Dependência Actuator e guia de configuração | Métricas, logs centralizados, traces, alertas, retenção e dashboards dependem do deployment |
| Supply Chain Security | Workflows para Gitleaks, CodeQL, Trivy, CycloneDX SBOM e Dependabot | Não activa GitHub 2FA, branch protection, revisão obrigatória, escopo de secrets, assinatura de artefactos ou pentest. O operador deve configurar esses controlos |

Consulta OWASP-COVERAGE.md para a matriz detalhada.

## Limites transversais

| Área | O que não fica resolvido automaticamente |
|---|---|
| Autorização de negócio | Permissões por registo, dono do recurso, tenant, organização ou objecto precisam de regras e testes específicos. |
| SQL injection | O código gerado usa repositórios Spring Data/JPQL parametrizado. Qualquer SQL nativo, query dinâmica ou acesso externo novo deve ser parametrizado e revisto. |
| XSS | Não existe filtro universal que torne qualquer texto seguro. A codificação deve ser feita conforme o contexto HTML, JavaScript, CSS ou URL no frontend; não renderizes entrada não confiável como HTML. |
| CORS | As origens localhost são valores de desenvolvimento. Define as origens exactas do frontend real. |
| CSRF | A protecção fica desactivada apenas para o modelo stateless com bearer tokens no header. Se introduzires cookies ou sessões, reavalia e configura CSRF. |
| Rate limiting | A chave inicial é o IP TCP do peer. Não substitui WAF, protecção por conta, quotas por utilizador ou reputação de IP. Não confies cegamente em X-Forwarded-For; configura proxies confiáveis. |
| Tokens | Access tokens emitidos continuam válidos até expirarem. Usa TTL curto e protege a chave de assinatura num secret manager em produção. |
| Segredos | .env é para desenvolvimento local. Em produção usa um gestor de segredos e nunca coloques segredos em imagens, repositórios ou artefactos partilhados. |
| Dependências | CI e self-tests não substituem CVE/SCA contínuo, SBOM e política de actualizações. |
| Testes de segurança | Testes unitários/estruturais não substituem SAST, DAST, fuzzing, testes de carga ou pentest independente. |

## Perfis e configuração

- **Development:** facilita desenvolvimento local; não deve ser promovido para produção sem revisão.
- **Standard:** baseline recomendada para serviços comuns.
- **Strict:** aplica opções mais restritivas, incluindo fail-closed no rate limiter.
- **Custom:** permite ajustar limites, durações e comportamento de falha.

Os perfis não seleccionam automaticamente módulos de negócio nem substituem o threat model. A baseline obrigatória continua activa. Docker é opcional. Sem Docker, o operador deve disponibilizar externamente a base de dados e Redis quando necessário.

## Verificações antes de produção

1. Define CORS, HTTPS, reverse proxy e cabeçalhos para o frontend/deployment reais.
2. Coloca JWT, passwords de base de dados e credenciais Redis num secret manager.
3. Usa migrações de esquema versionadas em vez de depender de ddl-auto=update para dados de produção.
4. Configura a cadeia de proxies confiáveis antes de usar IP do cliente para rate limiting.
5. Executa testes de integração contra as versões reais de PostgreSQL/MySQL/Redis e em ambiente multi-instância.
6. Adiciona autorização por recurso/tenant e testes negativos para cada endpoint de negócio.
7. Para Payments/Webhooks, implementa o adaptador de fornecedor, formato real de assinatura, processamento de eventos, reconciliação, política de idempotência/retenção e testes sandbox.
8. Para uploads, SSRF, MFA, WebAuthn e field encryption, completa as integrações e valida os respectivos protocolos.
9. Integra análise de dependências, secret scanning, SBOM, SAST/DAST e revisão independente.
10. Testa backups, recuperação, rotação de chaves, alertas e retenção dos eventos de auditoria.

## Referências

- Spring Boot System Requirements: https://docs.spring.io/spring-boot/system-requirements.html
- Spring Initializr Reference: https://docs.spring.io/initializr/docs/current/reference/html/
- OWASP Cheat Sheet Series: https://cheatsheetseries.owasp.org/
- OWASP Injection Prevention: https://cheatsheetseries.owasp.org/cheatsheets/Injection_Prevention_Cheat_Sheet.html
- OWASP Secure Application Development: https://cheatsheetseries.owasp.org/cheatsheets/Secure_Application_Development_Cheat_Sheet.html
