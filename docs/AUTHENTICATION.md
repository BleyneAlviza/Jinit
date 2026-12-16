# Autenticação local gerada pelo JInit

A autenticação local é opcional durante a criação. Quando activada, o projecto inclui registo, login, access tokens JWT, refresh tokens opacos com rotação, logout, endpoint do utilizador actual e uma rota protegida para administradores.

## Endpoints

| Método | Caminho | Acesso |
|---|---|---|
| POST | `/api/auth/register` | Público se `public-registration=true`; caso contrário exige ADMIN |
| POST | `/api/auth/login` | Público; credenciais válidas |
| POST | `/api/auth/refresh` | Público; refresh token válido |
| POST | `/api/auth/logout` | Access token autenticado e refresh token pertencente ao mesmo utilizador |
| GET | `/api/auth/me` | Utilizador autenticado |
| GET | `/api/admin/ping` | `ROLE_ADMIN` |

## Registo

Exemplo de pedido para o modo de login por email:

```json
{
  "username": "ana",
  "email": "ana@example.test",
  "password": "uma-palavra-passe-forte-com-mais-de-12"
}
```

A API não aceita roles no DTO. O novo utilizador recebe sempre `ROLE_USER`. Identificadores duplicados devolvem conflito; pedidos inválidos devolvem HTTP 400.

## Login

```json
{
  "identifier": "ana@example.test",
  "password": "uma-palavra-passe-forte-com-mais-de-12"
}
```

A resposta contém `accessToken`, `refreshToken`, `tokenType` e `expiresIn` (segundos). A aplicação cliente deve manter o refresh token em armazenamento protegido e nunca imprimir tokens na consola ou nos logs.

O endpoint de login tem um limite separado por IP: 10 pedidos em 5 minutos. Depois desse limite, novos pedidos recebem HTTP 429 durante 15 minutos; `Retry-After` informa o tempo restante. Este é um limite de pedidos ao endpoint, não apenas de falhas de autenticação. No perfil Development o contador é local à JVM; os perfis com Redis usam estado partilhado e operações atómicas.

## Primeiro administrador

O bootstrap está desactivado por padrão. Numa instalação nova, numa janela de manutenção e com uma única instância da aplicação em execução, pode ser activado temporariamente com:

```bash
BOOTSTRAP_ADMIN_ENABLED=true
BOOTSTRAP_ADMIN_USERNAME=admin
BOOTSTRAP_ADMIN_EMAIL=admin@example.test
BOOTSTRAP_ADMIN_PASSWORD='uma-frase-secreta-unica-com-pelo-menos-16-caracteres'
```

A aplicação cria o ADMIN apenas se ainda não existir um registo com `ROLE_ADMIN`. Se os identificadores estiverem ocupados, o arranque falha sem promover a conta existente. Depois de confirmar o evento `ADMIN_BOOTSTRAP outcome=CREATED`, desactive o bootstrap e retire a palavra-passe do ambiente. Não guarde estas variáveis em Git.

Execute o bootstrap com uma única instância activa; não é um mecanismo de provisionamento distribuído nem um substituto para uma operação administrativa auditada.

## Limites actuais

Este módulo não inclui MFA/TOTP, recuperação de palavra-passe, verificação de email, OAuth2/OIDC, login social, gestão avançada de contas nem denylist de access tokens. Desactivar uma conta impede novos logins e revoga refresh tokens quando a conta é verificada durante o refresh; access tokens já emitidos continuam válidos até expirarem.
