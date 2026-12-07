# Testar a API gerada com um telefone Android

O JInit é uma CLI para computador, não uma aplicação Android. O telefone funciona como cliente da API Spring Boot gerada, enquanto a aplicação corre no computador ou num servidor acessível pela rede.

## 1. Preparar uma API simples

Para o primeiro teste, escolhe PostgreSQL = não, H2, Docker = não e autenticação JWT. No computador:

```bash
cd <pasta-do-projecto-gerado>
./scripts/bootstrap-env.sh
set -a && . ./.env && set +a
./mvnw spring-boot:run
```

A aplicação usa a porta 8080 por padrão. Mantém o terminal aberto.

## 2. Encontrar o computador na rede

No Ubuntu, executa:

```bash
hostname -I
```

Usa o endereço LAN que pertence à mesma rede Wi-Fi do telefone, por exemplo `192.168.1.20`. Confirma que a firewall permite ligações locais à porta 8080. Não uses `localhost` no telefone: isso aponta para o próprio telefone.

No Android, usa uma aplicação REST nativa (por exemplo, um cliente HTTP) e configura a base URL:

```text
http://192.168.1.20:8080
```

Substitui o IP pelo endereço real do teu computador. Um cliente REST nativo evita a política CORS do browser. Se usares um cliente web, acrescenta a origem exacta desse cliente a `CORS_ALLOWED_ORIGINS` e reinicia a API.

## 3. Testar registo e login

Registo (`POST /api/auth/register`, se o registo público estiver activo):

```json
{
  "username": "teste",
  "email": "teste@example.test",
  "password": "uma-palavra-passe-forte-com-mais-de-12"
}
```

Login (`POST /api/auth/login`):

```json
{
  "identifier": "teste@example.test",
  "password": "uma-palavra-passe-forte-com-mais-de-12"
}
```

Guarda localmente os valores `accessToken` e `refreshToken`. Não os partilhes nem os coloques em capturas de ecrã públicas.

Depois chama `GET /api/auth/me` com o cabeçalho:

```text
Authorization: Bearer <accessToken>
```

## 4. Testar refresh e autorização

Renova (`POST /api/auth/refresh`):

```json
{
  "refreshToken": "<refreshToken-atual>"
}
```

Usa apenas o novo refresh token devolvido. Uma reutilização do token anterior é tratada como replay e revoga a família.

Um utilizador normal deve receber HTTP 403 ao chamar `GET /api/admin/ping`.

## 5. Primeiro administrador

Para testar o endpoint administrativo, activa o bootstrap apenas durante a primeira execução, com uma única instância da aplicação:

```bash
export BOOTSTRAP_ADMIN_ENABLED=true
export BOOTSTRAP_ADMIN_USERNAME=admin
export BOOTSTRAP_ADMIN_EMAIL=admin@example.test
export BOOTSTRAP_ADMIN_PASSWORD='<password-unique-de-16-ou-mais-caracteres>'
./mvnw spring-boot:run
```

Depois de confirmar `ADMIN_BOOTSTRAP outcome=CREATED`, pára a aplicação, desactiva o bootstrap, remove a password do ambiente e inicia novamente. Faz login como ADMIN e chama `GET /api/admin/ping` com o access token. O endpoint deve responder HTTP 200.

## Segurança do teste

Usa apenas dados fictícios e uma rede local confiável. Não exponhas a API, PostgreSQL ou Redis à Internet. A autenticação local ainda não inclui MFA, recuperação de password, verificação de email, OAuth2/OIDC ou revogação imediata de access tokens. Este guia descreve o procedimento esperado; a aplicação Spring Boot gerada não foi executada no ambiente de construção desta distribuição.
