# Bases de dados — jinit

| Opção | ID interno | Uso |
|---|---|---|
| PostgreSQL | `postgres` | Produção; integração Spring Data JPA e serviço no Compose |
| H2 | `h2` | Desenvolvimento e testes; em memória |
| Nenhuma | `none` | Projecto sem integração de base de dados |

Os IDs são validados contra os metadados oficiais do Spring Initializr antes do download.

## PostgreSQL

`application.yml` usa `DATABASE_URL`, `DATABASE_USERNAME` e `DATABASE_PASSWORD`. O Compose cria o serviço quando Docker está activo. Sem Docker, é necessária uma instância externa — `jinit doctor` avisa, mas não bloqueia a geração.

## H2

- URL predefinida: `jdbc:h2:mem:app_db;DB_CLOSE_DELAY=-1`.
- Consola H2 desactivada na configuração principal; apenas `application-dev.yml` a activa, com `web-allow-others: false`.
- Dados em memória são perdidos quando a aplicação para.
- Não cria contentor.
- O perfil de testes usa H2 em memória mesmo quando a produção usa PostgreSQL (dependency `h2` incluída).

## Validação

`security.yml`/`application.yml` e o manifesto são verificados por `jinit doctor`: a storage do rate limit (`redis`/`memory`/`none`) tem de ser coerente com dependências, configuração e Compose.
