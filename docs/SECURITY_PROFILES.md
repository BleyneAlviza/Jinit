# Perfis de segurança — jinit

Os perfis são modelos centralizados em `io.jinit.domain.SecurityProfile`. Cada perfil define limites, storage, comportamento de falha e requisitos de infraestrutura.

| Perfil | Pedidos/janela | Janela | Bloqueio | Storage | Falha Redis | Redis em runtime |
|---|---:|---:|---:|---|---|---|
| `development` | 300 | 1 min | 5 min | memória | não aplicável | não |
| `standard` | 120 | 1 min | 15 min | Redis | fail-open configurável | sim |
| `strict` | 60 | 1 min | 30 min | Redis | fail-closed obrigatório | sim |
| `custom` | 120 (base) | 1 min | 15 min | escolha do utilizador | configurável | conforme escolha |

## Development

Finalidade: desenvolvimento local e testes. O limitador em memória é local a uma JVM, **não distribuído** e inadequado para produção escalada. Não exige Redis para arrancar. Facilidades locais devem ser detectadas por verificações de produção.

## Standard

Finalidade: aplicações gerais. Usa Redis distribuído com script Lua atómico, bloqueio temporário por IP, cabeçalhos de segurança e CORS por allowlist. BCrypt strength 12 por omissão. Segredos em variáveis de ambiente. O Redis é necessário em tempo de execução, mas **não** no momento da geração.

## Strict

Limites mais baixos, fail-closed obrigatório, bloqueios mais longos e validação mais rigorosa. Pode exigir mais infraestrutura (proxies confiáveis, gestor de segredos). Seleccionar `strict` **não** torna a aplicação segura automaticamente.

## Custom

Ponto de partida configurável — não é um perfil inferior. Permite escolher autenticação, codificação de passwords, rate limiting, Redis, protecção de IP, JWT, sessões, CORS, CSRF, headers e auditoria dentro das capacidades implementadas (`jinit add ...` ainda não existe).

## Validação

`SecurityConfigValidator` produz `PASS`, `WARNING`, `ERROR` ou `CRITICAL` com explicações accionáveis. Combinações fundamentalmente inválidas (perfil desconhecido, `strict` com fail-open, BCrypt fora de 10–14) bloqueiam a geração; indisponibilidade de Redis em runtime é apenas aviso.
