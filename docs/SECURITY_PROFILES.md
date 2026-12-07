# Perfis de segurança

Os perfis são presets de configuração, não certificações nem garantias de segurança.

- `development`: facilita o desenvolvimento local; não deve ser promovido directamente para produção.
- `standard`: baseline equilibrada para aplicações comuns.
- `strict`: controlos mais exigentes, que podem requerer maior afinação operacional.
- `custom`: permite configurar explicitamente os controlos expostos pela CLI.

Os perfis definem parâmetros relacionados com a baseline, como rate limiting e armazenamento de limites. A estratégia de autenticação é uma escolha separada: `none` ou `jwt`.

Revise sempre a configuração resultante, segredos, CORS, origem confiável, dependências e ambiente antes de publicar.
