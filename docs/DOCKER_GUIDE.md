# Docker

Quando Docker é seleccionado, o JInit gera `compose.yaml`, `Dockerfile`, `.dockerignore`, `.env.example` e configuração de perfil `docker`.

```bash
./scripts/bootstrap-env.sh
docker compose up -d
SPRING_PROFILES_ACTIVE=docker ./mvnw spring-boot:run
```

O Compose disponibiliza serviços de apoio, como PostgreSQL e Redis quando necessários. A geração não exige contentores em execução. A aplicação deve ser iniciada depois de os serviços estarem saudáveis.

Os mapeamentos de portas são publicados em loopback por padrão para os serviços de dados. Não exponha PostgreSQL ou Redis directamente à Internet. Para testar a API por telefone na mesma rede Wi-Fi, inicie a aplicação no computador e aceda ao IP LAN do computador na porta da API; não exponha portas de base de dados ao telefone.
