# Configuração de segurança

A aplicação gerada mantém configuração em YAML e variáveis de ambiente. Os nomes concretos devem ser confirmados em `src/main/resources/application.yml` e `.env.example` do projecto gerado.

Pontos importantes:

- `security.jwt.current-secret` deve receber um segredo forte fora do Git.
- `security.jwt.current-kid` identifica a chave activa.
- `security.jwt.previous-secret` e `previous-kid` permitem validar tokens assinados pela chave anterior durante a rotação.
- `security.jwt.access-token-ttl` determina a duração do JWT e o `expiresIn` devolvido pela API.
- `jinit.security.tokens.refresh-expiration` define a duração do refresh token.
- CORS deve listar apenas origens confiáveis.
- O rate limiter global continua configurável por perfil. O endpoint POST /api/auth/login tem também um limite próprio por IP: 10 pedidos em 5 minutos; depois de exceder, responde HTTP 429 durante 15 minutos e envia Retry-After.
- O limite de login conta todos os pedidos ao endpoint, não apenas credenciais inválidas. No perfil Development o estado é local à JVM; nos perfis Redis é partilhado entre instâncias.
- Redis é necessário em runtime quando o rate limiter seleccionado usa backend Redis.
- Bootstrap de ADMIN é desactivado por padrão.

Não publique `.env`, chaves, passwords, tokens ou dumps de produção. O perfil `docker` usa nomes de serviços da rede Compose; quando a aplicação corre no host, configure `localhost`/`127.0.0.1` conforme a porta publicada.
