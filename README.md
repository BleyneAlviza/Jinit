# jinit — Inicializador modular e seguro de projectos Spring Boot

**Versão de desenvolvimento: 1.1.0-SNAPSHOT.** O JInit usa o Spring Initializr como motor de criação e acrescenta arquitectura, componentes seleccionáveis, módulos funcionais, dependências adicionais, baseline de segurança, ferramentas de desenvolvimento e distribuição multiplataforma.

**Seguro por omissão. Configurável por desenho. Compreensível para quem programa em português ou inglês.**

## Capacidades

| Área | O que o JInit disponibiliza |
|---|---|
| Spring Initializr | Metadados oficiais, catálogo de dependências por versão Spring Boot e geração do projecto |
| Arquitectura | Layered, Hexagonal, Clean e Modular (packages num módulo Maven único; não JPMS) |
| Estrutura | Selecção independente de Controller, Service, Repository, Entity, DTO, Mapper, Exception e Configuration |
| Módulos | Payments, Webhooks, Idempotency, Notifications, Audit, Secure Uploads, MFA TOTP, WebAuthn, SSRF Protection, Password Breach Check, Field Encryption, Observability, Account Recovery, Resource Ownership e Supply Chain Security |
| Pacotes adicionais | Catálogo dinâmico por versão Spring Boot, pesquisa por ID/nome e exclusão das dependências já geradas automaticamente |
| Segurança | Perfis Development, Standard, Strict e Custom, autenticação JWT, refresh rotation, rate limiting e controlos de segurança obrigatórios |
| Base de dados | PostgreSQL, MySQL, H2 ou nenhuma |
| Infraestrutura | Docker Compose, Dockerfile, .dockerignore, .env.example e configuração adequada a Docker ligado/desligado |
| Idiomas | CLI em português/inglês e código/documentação do projecto em português/inglês |
| Toolchain | Detecção e gestão de JDK, SDKMAN, doctor, verify, start e self-test |
| Distribuição | App-images Linux/Windows com runtime, instalação no PATH, desinstaladores e actualizador por GitHub Release |

## Requisitos

- JDK 21+ para compilar o JInit a partir do código-fonte.
- A app-image Linux/Windows inclui o runtime Java e não exige Java instalado no computador do utilizador final.
- Acesso à Internet para consultar start.spring.io e descarregar dependências do Maven Central.
- Docker é opcional. PostgreSQL, MySQL e Redis podem ser serviços externos.
- SDKMAN só é necessário quando pretendes instalar outras versões Java através do JInit.

## Compilar, executar e instalar localmente

    ./scripts/build.sh
    java -jar dist/jinit.jar --version
    java -jar dist/jinit.jar --help
    java -jar dist/jinit.jar self-test

Instalação local Linux:

    ./scripts/install.sh
    export PATH="$HOME/.local/bin:$PATH"
    jinit --version

Em Windows PowerShell, na raiz do repositório:

    .\scripts\build.ps1
    .\scripts\package-windows.ps1
    .\scripts\install.ps1 -NoBuild
    jinit --version

A instalação é por utilizador. No Linux, o launcher fica em ~/.local/bin/jinit e a app-image em ~/.local/lib/jinit/app. No Windows, a instalação fica em %LOCALAPPDATA%\Programs\JInit.

## Criar um projecto

    jinit --lang pt create

O assistente recolhe as escolhas e apresenta menus de selecção múltipla. Em terminais compatíveis, navega com as setas, marca/desmarca com Espaço, limpa com C e confirma com Enter. A disposição adapta-se à largura do terminal: uma, duas ou três colunas. Terminais sem TTY e CI mantêm uma entrada numerada para automação.

Exemplo não interactivo:

    jinit --lang pt create --non-interactive --name pagamentos-api --package ao.demo.pagamentos --java 21 --spring-boot 4.2.0 --project-language pt --architecture modular --db h2 --docker false --security-profile standard --authentication jwt --components controller,service,repository,entity,dto,mapper --modules payments,audit --packages lombok,mapstruct --output ./pagamentos-api

Confirma primeiro as versões disponíveis em jinit versions; a versão do exemplo não é uma promessa de disponibilidade futura.

### Montar o projecto por peças

O utilizador escolhe três conjuntos independentes:

1. **Arquitectura:** Layered, Hexagonal, Clean ou Modular. A opção Modular organiza o projecto por packages num único módulo Maven; não gera `module-info.java` (JPMS) — ver `docs/MODULAR.md`.
2. **Componentes estruturais:** controller, service, repository, entity, dto, mapper, exception e configuration. Os ficheiros são colocados nas pastas correspondentes à arquitectura escolhida.
3. **Módulos e pacotes:** os módulos acrescentam funcionalidades, pastas, classes e dependências; --packages adiciona outros pacotes disponíveis no catálogo do Spring Initializr para a versão Spring Boot seleccionada.

Exemplo: seleccionar payments acrescenta automaticamente webhooks e idempotency, activa as dependências persistentes necessárias e regista as opções no jinit-manifest.json. --modules e --components aceitam IDs separados por vírgulas; --packages recebe IDs do catálogo Spring Initializr.

### Pagamentos e webhooks

O scaffold de Payments exige autenticação e uma base de dados. O endpoint exige Idempotency-Key e gere o ciclo de vida da reserva (`IN_PROGRESS`, `SUCCEEDED`, `RETRYABLE_FAILURE`, `PERMANENT_FAILURE`, `UNKNOWN`) associado ao utilizador autenticado, com fingerprint SHA-256 do pedido, expiração da reserva e uma chave de idempotência estável para o fornecedor. A mesma chave com um pedido diferente é rejeitada; respostas `SUCCEEDED` são repetidas sem nova chamada ao gateway; falhas retentáveis permitem nova tentativa com a mesma chave; um resultado `UNKNOWN` é reconciliado antes de qualquer nova cobrança — nunca recarregado às cegas. O gateway predefinido falha de forma segura: não confirma nem simula pagamentos concluídos.

O módulo Webhooks permite a rota de callback apenas quando o módulo está seleccionado. A rota verifica a assinatura HMAC-SHA256 antes de confiar no payload, exige timestamp dentro de uma janela de cinco minutos e ID do evento, e guarda o ID com a impressão digital canónica do payload verificado (diferenças de formatação não contam como payload diferente). Uma repetição idêntica é um replay aceite sem repetir efeitos; o mesmo ID com dados diferentes é rejeitado com `409` e registado como conflito de segurança, sem substituir o evento original. O payload completo nunca é guardado.

**Integração externa continua obrigatória:** implementa o adapter do fornecedor (por exemplo, o gateway efectivamente escolhido) reenviando a chave de idempotência estável em cada tentativa, confirma o formato real da assinatura, processa os eventos, reconcilia pagamentos server-to-server e define políticas de retenção. O comportamento interno de idempotência e de deduplicação de webhooks está coberto por testes no projecto gerado; nenhum fornecedor real foi exercitado sem credenciais. Não uses o gateway de demonstração em produção.

### Idioma do código gerado

--lang escolhe o idioma da CLI; --project-language pt|en escolhe o idioma do projecto. Em projectos pt, os métodos de negócio e comentários escritos pelo JInit ficam em português; em projectos en, ficam em inglês. Nomes de classes, packages, pastas, módulos, opções e atributos de segurança permanecem em inglês. Métodos exigidos por Java/Spring/JPA e contratos de bibliotecas mantêm os nomes definidos pelos respectivos frameworks.

## Validar e arrancar

    jinit doctor ./pagamentos-api
    jinit verify ./pagamentos-api
    jinit start ./pagamentos-api --dry-run
    jinit start ./pagamentos-api --yes

doctor verifica a toolchain, permissões, .env, manifesto, configuração de segurança, Docker/Compose, Redis, bases de dados e portas. A verificação autenticada do Redis usa apenas credenciais do ambiente do processo (`REDIS_PASSWORD`); passwords guardadas no `.env` do projecto nunca são enviadas pelo diagnóstico. doctor --fix aplica apenas reparações seguras conhecidas. start valida o projecto, prepara .env com consentimento, inicia os serviços de apoio necessários e executa o Maven Wrapper.

Para executar os testes do próprio JInit:

    ./scripts/test.sh
    ./scripts/build.sh
    ./scripts/package.sh

## Perfis e limites de segurança

O JInit mantém uma baseline obrigatória: validação de entradas, respostas de erro sem detalhes internos, cabeçalhos de segurança, CORS configurável, autenticação/autorizações quando seleccionadas, rate limiting conforme o perfil e tratamento de segredos. Os módulos adicionais são opcionais e resolvem dependências conhecidas.

Nem todas as opções são integrações prontas a utilizar. MFA TOTP, WebAuthn, Secure Uploads, SSRF Protection, Password Breach Check e Field Encryption incluem contratos/scaffolds que exigem implementação e configuração adicionais. Resource Ownership fornece uma política/checklist que o programador tem de aplicar em cada caso de uso. Supply Chain Security gera workflows e ferramentas; não activa automaticamente 2FA, branch protection, revisão humana ou pentest. Nenhum perfil certifica uma aplicação nem garante ausência de vulnerabilidades.

H2 em memória destina-se a desenvolvimento/testes; os dados desaparecem quando a aplicação pára. Não o uses como armazenamento de produção.

## Instalação remota e actualizações

O instalador remoto e jinit update procuram a última GitHub Release, validam o SHA-256 e a versão do executável antes de substituir a app-image. Os artefactos de release esperados são:

- jinit-<versão>-linux.tar.gz;
- jinit-<versão>-windows-x64.zip;
- jinit-<versão>-source.zip;
- SHA256SUMS.txt.

**Estado da distribuição:** o repositório é público. A pré-release `v1.0.0-rc.2` está publicada e verificada (assets e checksums conferidos); a tag `v1.0.0-rc.3` existe, mas a sua Release aguarda reexecução do workflow após resolução do billing da conta GitHub — descarrega releases apenas quando aparecerem na página de Releases. A tag estável `v1.0.0` ainda não foi publicada; validação manual pendente (`docs/RC_TESTING_LINUX.md`).

Consulta docs/INSTALLATION.md para os comandos e condições de instalação remota. Não cries a tag v1.0.0 antes de a CI e os testes de geração de projectos estarem aprovados.

## Documentação

- docs/ARCHITECTURE.md — arquitectura do JInit.
- docs/MODULAR.md — o que a arquitectura Modular é (packages num módulo Maven único) e porque não é JPMS.
- docs/CLI_GUIDE.md — comandos e opções da CLI.
- docs/I18N.md — convenções de português/inglês.
- docs/INSTALLATION.md — instalação local/remota, actualização e remoção.
- docs/SECURITY-SCOPE.md e docs/OWASP-COVERAGE.md — cobertura e limites reais de segurança.
- docs/BUILD-STATUS.md e docs/TEST_REPORT.md — validação e resultados da CI.

Licença MIT. As aplicações geradas permanecem sujeitas às licenças das respectivas dependências.
