# Bases de dados

Opções suportadas pelo gerador:

- PostgreSQL: opção relacional principal para desenvolvimento e produção.
- H2: base leve para desenvolvimento/testes. O perfil de desenvolvimento pode activar a consola H2, limitada a local; não a exponha em produção.
- `none`: sem configuração de base de dados; autenticação persistente não pode ser gerada sem uma base compatível.

A autenticação usa Spring Data JPA e entidades `app_users` e `refresh_tokens`. Nesta versão, a configuração de schema ainda usa `ddl-auto: update` quando autenticação está activa. Isto não substitui migrações de schema versionadas. Antes de uma implantação de produção com dados persistentes, introduza e valide Flyway ou Liquibase e altere o comportamento de DDL para uma política controlada.
