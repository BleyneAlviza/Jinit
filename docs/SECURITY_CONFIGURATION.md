# Configuração de segurança

A aplicação gerada mantém configuração em YAML e variáveis de ambiente. Os nomes concretos devem ser confirmados em `src/main/resources/application.yml` e `.env.example` do projecto gerado.

Pontos importantes:

- `security.jwt.current-secret` deve receber um segredo forte fora do Git.
- `security.jwt.current-kid` identifica a chave activa.
- `security.jwt.previous-secret` e `previous-kid` permitem validar tokens assinados pela chave anterior durante a rotação.
- `security.jwt.access-token-ttl` determina a duração do JWT e o `expiresIn` devolvido pela API.
- `jinit.security.tokens.refresh-expiration` define a duração do refresh token.
- CORS deve listar apenas origens confiáveis.
- Redis é necessário em runtime quando o rate limiter seleccionado usa backend Redis.
- Bootstrap de ADMIN é desactivado por padrão.

Não publique `.env`, chaves, passwords, tokens ou dumps de produção. O perfil `docker` usa nomes de serviços da rede Compose; quando a aplicação corre no host, configure `localhost`/`127.0.0.1` conforme a porta publicada.
