# Ciclo de vida dos tokens

## Access token

O access token é JWT assinado com HS512, com `iss`, `aud`, `sub`, `jti`, `iat`, `nbf`, `exp` e a claim `roles`. O conversor JWT mapeia valores `ROLE_*` directamente para authorities Spring Security, sem prefixo `SCOPE_` adicional.

A duração comunicada no campo `expiresIn` deve corresponder ao valor `security.jwt.access-token-ttl` usado pelo emissor.

## Refresh token

O refresh token é opaco e criado com 32 bytes criptograficamente aleatórios. Só o hash SHA-256 é persistido. O token é rodado em cada renovação; o token anterior fica revogado e guarda o hash do sucessor.

A leitura do token para refresh usa bloqueio pessimista dentro de uma transacção. Uma segunda utilização de token já rodado é tratada como reutilização e revoga a família. Pedidos simultâneos com o mesmo token podem resultar em um refresh inicialmente aceite e o outro a revogar a família após detectar a reutilização; o cliente deve serializar renovações e não repetir automaticamente um refresh cujo resultado seja desconhecido.

O logout só revoga a família quando o refresh token pertence ao utilizador autenticado. Tokens revogados, expirados ou desconhecidos não permitem criar novos tokens.

## Limitação importante

Não existe denylist para access tokens. Um JWT já emitido não é invalidado imediatamente por logout ou pela desactivação da conta; permanece aceite até expirar, excepto se a aplicação adicionar um mecanismo de introspecção/revogação. Mantenha a duração do access token curta e configure correctamente o relógio dos servidores.
