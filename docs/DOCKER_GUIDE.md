# Docker

Quando Docker é seleccionado, o JInit gera `compose.yaml`, `Dockerfile`, `.dockerignore`, `.env.example` e configuração de perfil `docker`.

```bash
./scripts/bootstrap-env.sh
docker compose up -d
set -a && . ./.env && set +a
./mvnw spring-boot:run
```

A aplicação corre no host e usa as portas publicadas em `localhost`; o perfil predefinido já aponta para `localhost`. O perfil `docker` (`application-docker.yml`) usa os nomes de serviço `postgres` e `redis` e só deve ser activado quando a própria aplicação corre dentro da rede do Compose.

O Compose disponibiliza serviços de apoio, como PostgreSQL e Redis quando necessários. A geração não exige contentores em execução. A aplicação deve ser iniciada depois de os serviços estarem saudáveis.

Os mapeamentos de portas são publicados em loopback por padrão para os serviços de dados. Não exponha PostgreSQL ou Redis directamente à Internet. Para testar a API por telefone na mesma rede Wi-Fi, inicie a aplicação no computador e aceda ao IP LAN do computador na porta da API; não exponha portas de base de dados ao telefone.

## Imagem de compilação

O `Dockerfile` usa `ARG JAVA_VERSION` com a versão Java escolhida para o projecto e as imagens oficiais `maven:3.9-eclipse-temurin-${JAVA_VERSION}` e `eclipse-temurin:${JAVA_VERSION}-jre`. As imagens estão disponíveis para Java 17, 21 e 25. A geração com Docker para Java 27 é recusada enquanto não existir a imagem Maven oficial correspondente; gere o projecto sem Docker ou escolha Java 25.

O `Dockerfile` executa o build dentro da imagem e arranca a aplicação com um utilizador sem privilégios. O Compose gerado disponibiliza apenas serviços de apoio (PostgreSQL/Redis) e publica as portas em loopback; a aplicação corre no host ou noutro contentor gerido separadamente.

## Validação desta versão

Os quatro projectos Docker gerados na matriz Java 25 tiveram o `compose.yaml` validado com parser YAML, incluindo serviços, healthchecks, portas loopback, volumes e segredos obrigatórios. Os Dockerfiles foram verificados quanto ao `ARG JAVA_VERSION`, imagem Maven, imagem de runtime e utilizador sem privilégios. O `jinit doctor` confirmou Docker 29.1.3 e Docker Compose v5.5.1 com daemon acessível. Nenhum contentor foi iniciado; `docker compose up`, `docker compose config` pela CLI e o build real das imagens não foram executados neste ambiente.
