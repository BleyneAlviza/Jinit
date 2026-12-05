# Integração com Spring Initializr — jinit

## Endpoints oficiais

| Endpoint | Uso |
|---|---|
| `GET https://start.spring.io/metadata/client` | Metadados da aplicação cliente (Java, Boot, dependências, formatos) |
| `GET https://start.spring.io/dependencies?bootVersion=...` | Catálogo de dependências para a versão Boot seleccionada |
| `GET https://start.spring.io/starter.zip?...` | Projecto completo em ZIP |

Aceite: `application/vnd.initializr.v2.3+json` para metadados; `application/zip` para o ZIP. User-Agent: `jinit/<versão>`.

## Parâmetros enviados

`type=maven-project`, `language=java`, `packaging=jar`, `javaVersion`, `bootVersion`, `groupId`, `artifactId`, `version=0.0.1-SNAPSHOT`, `name`, `description`, `packageName`, `dependencies`, `configurationFileFormat=yaml`.

Todos os valores são codificados com `URLEncoder`; nunca é concatenada entrada do utilizador sem codificação.

## Cache

- Local: `$XDG_CACHE_HOME/jinit/initializr.json` ou `~/.cache/jinit/initializr.json`.
- Validade: 1 hora.
- Se o serviço estiver indisponível e existir cache válido, o CLI avisa e usa o catálogo em cache.
- Sem serviço e sem cache: erro localizado, sem inventar entradas.

## Segurança de download

- Limite de 50 MiB para resposta e de 5 MiB para metadados.
- Verificação da assinatura ZIP antes de extrair.
- Limites: 10.000 entradas, 50 MiB por ficheiro, 250 MiB extraídos.
- Protecção contra ZIP Slip e paths absolutos.
- Extracção em directório temporário; publicação final apenas após validação estrutural (`ATOMIC_MOVE` quando suportado).

## Testes

`InitializrClientTest` usa um servidor HTTP local para metadados, catálogo e download, cobrindo cache, fallback offline, erros HTTP e validação de dependências.
