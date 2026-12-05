# Docker — jinit

Quando Docker é seleccionado, o gerador escreve `compose.yaml`, `Dockerfile`, `.dockerignore`, `.env.example` e `docs/DOCKER-GUIDE.md` no projecto gerado.

## Serviços gerados

| Configuração | Serviços |
|---|---|
| PostgreSQL + perfil standard/strict | `postgres`, `redis` |
| H2 + perfil development | nenhum |
| Sem base de dados e sem Redis | nenhum (`compose.yaml` não é criado) |

O Compose usa imagens com versão fixa (`postgres:17-alpine`, `redis:7.4-alpine`), volumes nomeados, health checks, portas limitadas a `127.0.0.1`, `restart: unless-stopped` e `container_name`.

## Arranque

```bash
./scripts/bootstrap-env.sh
docker compose up -d
set -a && . ./.env && set +a
SPRING_PROFILES_ACTIVE=docker ./mvnw spring-boot:run
```

## Rede: host vs contentores

- Aplicação no host: `application.yml` usa `localhost` como predefinição.
- Aplicação dentro do Compose: activar o perfil `docker`; `application-docker.yml` usa os nomes de serviço `postgres` e `redis`.
- Nunca usar `localhost` dentro de um contentor para falar com outro serviço do Compose.

## Segredos

Apenas `.env.example` é gerado; `.env` é ignorado pelo Git. `scripts/bootstrap-env.sh` gera valores aleatórios localmente e define permissão `600`. Nunca comitar `.env`.

## Redis e geração

A geração **não** exige que o Redis esteja a correr. O comando `jinit doctor` reporta "Redis indisponível" como aviso de serviço opcional, distinto de projecto inválido.
