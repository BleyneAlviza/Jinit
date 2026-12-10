# Escopo de segurança — JInit 0.7.0-SNAPSHOT

## Objectivo

O JInit fornece uma baseline de segurança reutilizável para APIs Spring Boot, para reduzir omissões frequentes em projectos criados manualmente ou com assistência de IA. A baseline é gerada como código normal, pode ser inspeccionada e configurada pelo programador, e vem acompanhada por testes e documentação.

**Não é uma certificação de segurança, auditoria independente ou garantia de que qualquer aplicação gerada esteja livre de vulnerabilidades.** A segurança final depende também das regras de negócio, dados, frontend, infra-estrutura e operação adicionados ao projecto.

## O que o JInit gera

Quando a autenticação JWT está seleccionada:

- Registo, login, refresh, logout e endpoint do utilizador autenticado.
- Password encoder configurável: BCrypt ou Argon2id. Os hashes são armazenados; as passwords em texto simples não são persistidas.
- Access tokens HS512 com validação de assinatura, algoritmo, KID, issuer, audience e claims temporais.
- Refresh tokens opacos com 256 bits aleatórios; a base de dados guarda SHA-256, não o valor original. A rotação é de utilização única, com detecção de reutilização e revogação da família.
- Autorização por omissão para rotas privadas, method security, rota administrativa e registo público desactivado por omissão.
- Bootstrap administrativo opt-in, sem password predefinida.
- Auditoria estruturada para registo, login, refresh, reutilização, logout e negação de autorização, sem registar tokens, hashes de password ou corpos dos pedidos.

A baseline comum também gera:

- CORS com allowlist explícita e credenciais desactivadas.
- Cabeçalhos de segurança, incluindo CSP, HSTS, X-Content-Type-Options, protecção contra framing, Referrer-Policy e Permissions-Policy.
- Validação Bean Validation nos DTOs gerados, limites de tamanho/campo e rejeição de propriedades JSON desconhecidas.
- Respostas Problem Details sem stack traces, mensagens de excepção ou detalhes de SQL expostos ao cliente.
- Rate limiting configurável; quando Redis é seleccionado, usa scripts Lua atómicos e bloqueio temporário por IP. O comportamento padrão de falha é fail-closed.
- Bootstrap local de segredos, .env ignorado pelo Git, ACL restrita no Windows, permissões POSIX 600 no Unix e scripts de rotação de chaves JWT.
- Testes gerados para autenticação, autorização negativa, casos JWT inválidos, rotação/reutilização de refresh tokens e estrutura de segurança.

Consulta OWASP-COVERAGE.md para a matriz detalhada e limites por controlo.

## Limites importantes

| Área | O que não fica resolvido automaticamente |
|---|---|
| Autorização de negócio | Permissões por registo, dono do recurso, tenant, organização ou objecto precisam de regras e testes específicos. |
| SQL injection | O código gerado usa repositórios Spring Data/JPQL parametrizado. Qualquer SQL nativo, query dinâmica ou acesso externo novo deve ser parametrizado e revisto. |
| XSS | Não existe um filtro universal que torne qualquer texto seguro. A codificação deve ser feita conforme o contexto HTML, JavaScript, CSS ou URL no frontend; não renderizes entrada não confiável como HTML. |
| CORS | As origens localhost são valores de desenvolvimento. Define as origens exactas do frontend real. |
| CSRF | A protecção fica desactivada apenas para o modelo stateless com bearer tokens no header. Se introduzires cookies ou sessões, reavalia e configura CSRF. |
| Rate limiting | A chave inicial é o IP TCP do peer. Não substitui WAF, protecção por conta, quotas por utilizador ou reputação de IP. Não confies cegamente em X-Forwarded-For; configura proxies confiáveis. |
| Tokens | Access tokens emitidos continuam válidos até expirarem. Usa TTL curto e protege a chave de assinatura num secret manager em produção. |
| Segredos | .env é para desenvolvimento local. Em produção usa um gestor de segredos e nunca coloques segredos em imagens, repositórios ou artefactos partilhados. |
| Dependências | A suite de testes não é uma verificação CVE. Ainda não há gate SCA automatizado, SBOM ou política automática de actualizações. |
| Testes de segurança | Testes unitários/estruturais não substituem SAST, DAST, fuzzing, testes de carga ou pentest independente. |

MFA, recuperação de password, verificação de email, OAuth2/OIDC como provedor de login, quotas por conta, gestão de sessões web e jinit update não fazem parte da baseline actual.

## Perfis e configuração

- **Development:** facilita desenvolvimento local; não deve ser promovido para produção sem revisão.
- **Standard:** baseline recomendada para serviços comuns.
- **Strict:** aplica opções mais restritivas, incluindo fail-closed no rate limiter.
- **Custom:** permite ajustar limites, durações e comportamento de falha.

Docker é opcional. Quando está activo, o JInit gera a configuração YAML e o Compose para os serviços seleccionados. Sem Docker, gera application.properties; o operador deve disponibilizar externamente a base de dados e Redis quando necessário.

## Verificações antes de produção

1. Define CORS, HTTPS, reverse proxy e cabeçalhos para o frontend/deployment reais.
2. Coloca JWT, passwords de base de dados e credenciais Redis num secret manager.
3. Usa migrações de esquema versionadas em vez de depender de ddl-auto=update para dados de produção.
4. Configura a cadeia de proxies confiáveis antes de usar IP do cliente para rate limiting.
5. Executa testes de integração contra as versões reais de PostgreSQL/MySQL/Redis e em ambiente multi-instância.
6. Adiciona autorização por recurso/tenant e testes negativos para cada endpoint de negócio.
7. Integra análise de dependências, secret scanning, SBOM, SAST/DAST e revisão independente.
8. Testa backups, recuperação, rotação de chaves, alertas e retenção dos eventos de auditoria.

## Referências

- Spring Boot System Requirements: https://docs.spring.io/spring-boot/system-requirements.html
- Spring Initializr Reference: https://docs.spring.io/initializr/docs/current/reference/html/
- OWASP Cheat Sheet Series: https://cheatsheetseries.owasp.org/
- OWASP Injection Prevention: https://cheatsheetseries.owasp.org/cheatsheets/Injection_Prevention_Cheat_Sheet.html
- OWASP Secure Application Development: https://cheatsheetseries.owasp.org/cheatsheets/Secure_Application_Development_Cheat_Sheet.html
