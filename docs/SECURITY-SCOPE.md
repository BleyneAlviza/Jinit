# Security scope e decisões técnicas do MVP

## Objectivo

Reduzir omissões repetidas em projectos Spring Boot criados manualmente ou com assistência de IA. O gerador fornece uma baseline que é visível no código, configurável por ambiente e acompanhada por testes/documentação.

## Controlos presentes

O starter também inclui testes estruturais JUnit que verificam a presença das classes obrigatórias, os pontos-chave da configuração de segurança, o rate limiter quando activo e a separação entre controllers e repositories. São guardrails de regressão — não provam a ausência de vulnerabilidades.

| Área | Implementação | Limite conhecido |
|---|---|---|
| Autenticação API | Spring Security Resource Server, JWT HS512 | Não inclui gestão de utilizadores, login ou MFA |
| Rotação JWT | `kid`, chave actual + anterior | A chave é simétrica; serviços verificadores têm acesso ao segredo |
| Rate limit | Redis Lua, contador + TTL atómicos | Janela fixa, inicialmente por IP |
| Bloqueio IP | Chave Redis com TTL após exceder limite | Não substitui WAF nem reputação de IP |
| SQL injection | Regras de JPA/queries parametrizadas no `AGENTS.md` | Consultas nativas continuam a exigir revisão |
| XSS | CSP + política para não renderizar HTML não confiável | Encoding contextual é responsabilidade do frontend |
| CORS | Origens explícitas | Tem de ser ajustado ao frontend real |
| CSRF | Desactivado para bearer stateless | Reavaliar se houver cookies de autenticação |
| Segredos | Ambiente local `.env`, Git ignore e chaves aleatórias | Produção deve usar secret manager |
| Erros | Problem Details sem stack trace | Logs e correlação devem ser integrados na operação |

## Porque não existe um único “filtro anti-XSS/SQLi”

Tentar remover caracteres perigosos de toda a entrada causa falsos positivos e não resolve as diferenças entre SQL, HTML, JavaScript, URL, shell e outras linguagens. A defesa correcta é contextual: queries parametrizadas para SQL; encoding adequado ao contexto de saída; sanitização allowlist apenas quando HTML rico é intencional; validação de esquema e tamanho nas fronteiras.

## Estratégia de segurança recomendada para versões futuras

1. **Identidade completa:** utilizadores, password hashing, login, recuperação, MFA, refresh tokens rotativos e revogação.
2. **Autorização:** roles/permissões e controlo por recurso, com testes negativos por endpoint.
3. **Rate limit granular:** por IP, conta, utilizador, rota e custo; janelas deslizantes ou token bucket; allow/deny lists administradas.
4. **Auditoria:** eventos de login, alterações privilegiadas, bloqueios, mudanças de permissões e exportações.
5. **Supply chain:** SBOM, verificação de dependências, assinatura de artefactos, secret scanning e política de actualizações.
6. **Segurança de API:** idempotência em operações críticas, quotas por cliente, limites de payload e protecção de uploads.
7. **Operação:** TLS, reverse proxy confiável, firewall, backups testados, métricas, alertas e runbooks.
8. **Validação contínua:** Testcontainers para Redis/PostgreSQL, testes de autorização, SAST/DAST e testes de abuso.
9. **Arquitecturas adicionais:** hexagonal/clean, módulos independentes e geração de testes de fronteira.
10. **Doctor/audit avançado:** detectar configurações removidas, dependências vulneráveis e divergências em relação ao manifesto.

## Referências técnicas

- Spring Boot System Requirements: https://docs.spring.io/spring-boot/system-requirements.html
- Spring Initializr Reference: https://docs.spring.io/initializr/docs/current/reference/html/
- OWASP Cheat Sheet Series: https://cheatsheetseries.owasp.org/
- OWASP Injection Prevention: https://cheatsheetseries.owasp.org/cheatsheets/Injection_Prevention_Cheat_Sheet.html
- OWASP Secure Application Development: https://cheatsheetseries.owasp.org/cheatsheets/Secure_Application_Development_Cheat_Sheet.html

## 0.2.0-rc1 changes and limits

The generator now supports rate-limit profile presets (`development`, `standard`, `strict`, `custom`), explicit request/window/ban/failure-mode settings and BCrypt strength configuration. Redis dependencies, application properties, Compose service and environment entries are generated only when rate limiting is enabled.

The generator also caps Initializr downloads and ZIP expansion, validates Java package identifiers, rejects unknown CLI flags and publishes generated projects from a temporary staging directory only after verification. It requests the Spring Initializr v2.3 HAL/JSON metadata and checks requested Java versions and dependency IDs before requesting a ZIP. Live metadata validation could not be executed here because DNS resolution is unavailable.

These additions do not implement a complete identity system. Login, registration, account recovery, MFA, refresh-token rotation/reuse detection, session authentication, OAuth2/OIDC login, additional architecture generators, post-generation module mutation and automated CVE scanning remain unimplemented. The generated BCrypt bean is not connected to a login flow.
