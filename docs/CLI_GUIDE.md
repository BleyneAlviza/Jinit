# Guia da CLI do JInit 1.0.0-SNAPSHOT

## Requisitos

- JDK 21+ para compilar o próprio JInit.
- Internet para consultar o Spring Initializr e descarregar o projecto e dependências.
- Maven Wrapper no projecto gerado; Maven global é opcional.
- Docker é opcional e só é necessário quando o projecto usa serviços em contentores.
- SDKMAN é opcional para instalar/fixar outras versões Java.

## Comandos principais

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
    jinit update
    jinit --version

versions consulta os catálogos Java/Spring Boot do Initializr e a recomendação LTS. java current detecta o JDK activo; java list mostra instalações e candidatos SDKMAN; java install instala um candidato SDKMAN; java pin grava .sdkmanrc por projecto. update procura a última GitHub Release, verifica os checksums e actualiza a app-image instalada.

## Criar projectos

create pode ser interactivo ou não-interactivo. Opções relevantes:

| Opção | Descrição |
|---|---|
| --name | Nome do projecto |
| --package | Package Java base |
| --java | Versão Java-alvo |
| --spring-boot | Versão Spring Boot |
| --project-language pt|en | Idioma do código e documentação gerados |
| --lang pt|en | Idioma da interface JInit |
| --architecture layered|hexagonal|clean|modular | Arquitectura do projecto |
| --db postgres|mysql|h2|none | Base de dados |
| --docker true|false | Infraestrutura Docker e compose.yaml |
| --security-profile development|standard|strict|custom | Perfil de segurança |
| --authentication jwt|none | Autenticação local; JWT é a predefinição |
| --password-encoder bcrypt|argon2id | Codificador de passwords |
| --login-identifier email|username | Identificador de login |
| --public-registration true|false | Registo público; desactivado por omissão |
| --access-token-ttl | Duração do access token |
| --refresh-token-ttl | Duração do refresh token |
| --rate-limit true|false | Activar/desactivar rate limiting |
| --rate-limit-max | Pedidos permitidos por janela |
| --rate-limit-window | Duração da janela |
| --rate-limit-ban-duration | Duração do bloqueio temporário |
| --rate-limit-fail-mode fail-open|fail-closed | Comportamento quando o armazenamento Redis falha |
| --components | Componentes estruturais separados por vírgulas |
| --modules | Módulos funcionais separados por vírgulas |
| --packages | IDs de pacotes adicionais do Spring Initializr separados por vírgulas |
| --output | Pasta de destino |
| --non-interactive | Não apresentar perguntas adicionais |

Exemplo:

    jinit --lang pt create --non-interactive --name pagamentos-api --package ao.demo.pagamentos --java 21 --project-language pt --architecture modular --db h2 --docker false --security-profile standard --authentication jwt --components controller,service,repository,entity,dto,mapper --modules payments,audit --packages lombok,mapstruct --output ./pagamentos-api

Confirma as versões disponíveis em jinit versions; valores de exemplo não garantem que uma versão permaneça no catálogo futuro.

### Arquitectura, componentes, módulos e pacotes

A arquitectura define a organização geral: Layered, Hexagonal, Clean ou Modular (packages num único módulo Maven; não JPMS — ver `docs/MODULAR.md`). Separadamente, o utilizador pode seleccionar qualquer combinação dos componentes controller, service, repository, entity, dto, mapper, exception e configuration. O JInit coloca os ficheiros nas pastas próprias da arquitectura seleccionada.

Os módulos funcionais incluem:

- Payments, Webhooks e Idempotency;
- Account Recovery e Resource Ownership;
- Notifications e Audit;
- Secure Uploads, MFA TOTP, WebAuthn, SSRF Protection, Password Breach Check e Field Encryption;
- Observability e Supply Chain Security.

O resolvedor acrescenta pré-requisitos e dependências conhecidos. Por exemplo, Payments inclui Webhooks e Idempotency, exige autenticação e uma base de dados persistente; Webhooks exige armazenamento persistente para deduplicação de eventos.

--packages apresenta dependências disponibilizadas pelo catálogo Spring Initializr para a versão Spring Boot escolhida. Os IDs são validados antes de serem enviados ao Initializr; os pacotes obrigatórios e drivers seleccionados por outras opções não precisam de ser seleccionados outra vez.

A selecção interactiva utiliza checkboxes. Em terminais compatíveis, usa setas, Espaço para marcar/desmarcar, C para limpar e Enter para confirmar. A disposição adapta-se a uma, duas ou três colunas. Em CI, scripts e sessões sem TTY, permanece o fallback numerado.

## Idioma versus identificadores técnicos

O idioma da interface e o idioma do projecto são independentes. Em projectos pt, os métodos de negócio próprios do JInit e os comentários gerados são escritos em português; em projectos en, são escritos em inglês.

Os nomes de classes, packages, pastas, módulos, flags e atributos de segurança permanecem em inglês. Métodos obrigatórios de Java/Spring/JPA, métodos derivados de Spring Data e contratos de bibliotecas também permanecem em inglês para não quebrar convenções externas.

## Diagnóstico e reparação segura

    jinit doctor ./api
    jinit doctor --fix ./api

doctor verifica o runtime do JInit, JAVA_HOME, javac face ao Java-alvo, Maven, mvnw, permissões dos scripts, .env e segredos, coerência do manifesto, perfil de segurança, Docker/Compose, Redis, PostgreSQL/MySQL e portas em uso.

doctor --fix só executa reparações seguras e idempotentes: torna scripts gerados conhecidos executáveis e repõe .env com permissões 600. Recusa caminhos fora do projecto e não segue links simbólicos. Se o diagnóstico encontrar erros bloqueantes, termina com código diferente de zero.

## Arranque guiado

    jinit start ./api --dry-run
    jinit start ./api
    jinit start ./api --yes
    jinit start ./api --no-docker

start exige um projecto com manifesto JInit. Mostra o plano, pede consentimento para criar .env com segredos aleatórios e, quando os serviços são necessários e Docker está disponível, pode executar docker compose up -d após confirmação. Aguarda Redis e PostgreSQL quando configurados; só inicia a aplicação depois dos controlos de disponibilidade. --dry-run não cria ficheiros; --yes aceita as perguntas; --no-docker assume serviços externos.

## Opções de autenticação

    jinit add authentication ./api --yes --password-encoder argon2id --login-identifier email --public-registration false

add authentication altera apenas projectos gerados pelo JInit. Faz preflight de conflitos, protege links simbólicos, apresenta o plano e só altera o POM depois de aceite. Não é um migrador universal para qualquer aplicação Spring Boot.

## Segurança dos módulos

Payments exige autenticação, base de dados e Idempotency-Key. O JInit armazena hash SHA-256 namespaced, não a chave original; o scaffold não implementa expiração/retention nem replay da resposta original. O gateway de pagamento predefinido falha de forma segura e tem de ser substituído por um adapter real.

Webhooks só abre a rota pública de callback quando o módulo é seleccionado. O endpoint valida HMAC-SHA256, timestamp com tolerância de cinco minutos e ID do evento; o armazenamento guarda ID e hash do payload para deduplicação. Confirma o formato de assinatura do fornecedor e implementa processamento/reconciliação server-to-server antes de produção.

Os restantes módulos podem incluir interfaces e scaffolds, não integrações completas. Consulta docs/SECURITY-SCOPE.md e docs/OWASP-COVERAGE.md antes de os utilizar em produção.

## Packages Java

Usa packages qualificados, por exemplo ao.exemplo.api. Um package de segmento único é válido em Java, mas não segue a convenção habitual de domínio invertido e pode gerar um aviso.
