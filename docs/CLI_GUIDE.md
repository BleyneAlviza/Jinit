# Guia da CLI do JInit

## Requisitos

- JDK 21 ou superior para compilar e executar o próprio JInit.
- Ligação à Internet para consultar o Spring Initializr e descarregar o projecto base.
- Maven Wrapper no projecto gerado; Maven global é opcional.
- Docker apenas quando o utilizador escolher executar serviços por contentores.
- SDKMAN opcional para instalar e fixar outras versões Java por utilizador.

## Comandos

```bash
jinit create
jinit --lang pt create
jinit --lang en create
jinit versions
jinit java current
jinit java list
jinit java install 25-tem
jinit java pin 25-tem .
jinit doctor .
jinit doctor --fix .
jinit verify .
jinit start . --dry-run
jinit start . --yes
jinit self-test
jinit config language
jinit config set language pt
jinit add authentication ./project --yes
jinit --version
```

`versions` consulta os catálogos de Java/Spring Boot do Initializr e a recomendação LTS. `java current` detecta o JDK activo; `java list` mostra instalações e candidatos SDKMAN; `java install` instala um candidato SDKMAN; `java pin` grava `.sdkmanrc` por projecto.

`create` pode ser interactivo ou não-interactivo. Opções relevantes:

- `--java <versão>`: Java-alvo do projecto.
- `--spring-boot <versão>`: versão Spring Boot seleccionada.
- `--project-language pt|en`: idioma da documentação gerada.
- `--lang pt|en`: idioma da interface JInit.
- `--architecture layered|hexagonal|clean|modular`: arquitectura do código gerado.
- `--db postgres|h2|none`: base de dados.
- `--docker true|false`: infraestrutura Docker e `compose.yaml`.
- `--security-profile development|standard|strict|custom`: baseline de segurança.
- `--rate-limit true|false`, `--rate-limit-max`, `--rate-limit-window`, `--rate-limit-ban-duration`, `--rate-limit-fail-mode`: limitação de pedidos.
- `--authentication jwt|none`: autenticação local; `none` é a predefinição.
- `--password-encoder bcrypt|argon2id`, `--login-identifier email|username`, `--public-registration true|false`: política de autenticação.
- `--access-token-ttl` e `--refresh-token-ttl`: duração dos tokens; o access token tem máximo de 1 hora.
- `--output <pasta>` e `--non-interactive`: destino e execução sem perguntas.

O assistente assinala a recomendação LTS, a predefinição do Initializr e o JDK instalado. A recomendação não é uma imposição: o utilizador escolhe qualquer versão apresentada como suportada.

Erros de opções inválidas são detectados antes de qualquer pedido de rede. Em modo não-interactivo, combinações incompatíveis (por exemplo autenticação sem base de dados ou registo público sem autenticação) são rejeitadas com uma mensagem accionável.

## Diagnóstico e reparação segura

```bash
jinit doctor ./api
jinit doctor --fix ./api
```

`doctor` verifica o runtime do JInit, `JAVA_HOME`, o compilador `javac` face ao Java-alvo do projecto, Maven, `mvnw`, permissões dos scripts, `.env` e respectivo segredo JWT, coerência do manifesto, perfil de segurança, Docker, Redis, PostgreSQL e portas em uso. Redis só passa após resposta `PONG` (e `AUTH`, quando configurado); PostgreSQL é verificado apenas ao nível da porta TCP, sem autenticar credenciais ou consultar a base de dados.

`doctor --fix` só executa reparações seguras e idempotentes: adiciona permissão de execução a `mvnw` e aos scripts gerados conhecidos e repõe `.env` com permissões `600`. Recusa caminhos fora do projecto e não segue links simbólicos. Se o diagnóstico encontrar erros bloqueantes, o comando termina com código diferente de zero mesmo depois das reparações.

## Arranque guiado

```bash
jinit start ./api --dry-run
jinit start ./api
jinit start ./api --yes
jinit start ./api --no-docker
```

`start` exige um projecto JInit com manifesto. Mostra o plano, pede consentimento para criar `.env` com segredos aleatórios e, quando o projecto exige serviços e o Docker está disponível, pergunta antes de executar `docker compose up -d`. Depois aguarda até 60 segundos por Redis (`PING`/`PONG`) e pela porta TCP do PostgreSQL. Só arranca `./mvnw spring-boot:run` depois de os serviços passarem estes controlos. `--dry-run` não cria ficheiros; `--yes` aceita as perguntas; `--no-docker` assume serviços externos já configurados. Se Redis/PostgreSQL estiverem em baixo, termina com código 3 e não inicia a aplicação.

## Opções de autenticação

```bash
jinit add authentication ./api --yes \
  --password-encoder bcrypt --login-identifier email --public-registration false
```

`add authentication` altera apenas projectos com manifesto JInit. Faz preflight de conflitos, protege links simbólicos, pede confirmação e só altera o POM depois de aceite. As opções disponíveis são `--password-encoder bcrypt|argon2id`, `--login-identifier email|username` e `--public-registration true|false`. Revê sempre o plano apresentado antes de usar `--yes`.

## Idioma versus identificadores técnicos

O idioma da interface e o idioma da documentação são opções independentes. Pastas, packages, nomes de classes e identificadores técnicos permanecem em inglês para manter convenções Java/Spring e compatibilidade com ferramentas. Traduzir `authentication` para `autenticacao`, por exemplo, não é necessário para gerar documentação em português e pode prejudicar consistência entre módulos e bibliotecas.

## Packages Java

Use packages qualificados como `ao.exemplo.api`. Um package de segmento único é válido pela linguagem Java, mas não segue a convenção habitual de domínio invertido e pode gerar um aviso.

## Adicionar autenticação a projecto existente

`jinit add authentication [pasta]` destina-se a projectos gerados pelo JInit. O comando analisa o manifesto, verifica conflitos, apresenta o plano e pede confirmação. Use `--yes` apenas depois de rever o alvo. Não é um migrador universal para qualquer aplicação Spring Boot.
