# Instalação do JInit 0.7.0

## Requisitos

- JDK 21+ para compilar a CLI a partir do código-fonte e criar pacotes de plataforma.
- Runtime Java 21+ apenas para executar directamente um JAR pré-compilado.
- As app-images Linux e Windows incluem um runtime próprio e não exigem Java instalado no computador anfitrião.
- Acesso à Internet para gerar projectos através do Spring Initializr.
- Maven 3.9+ para executar a suite JUnit do JInit; os projectos gerados incluem Maven Wrapper.
- Docker é opcional e só é necessário quando o projecto gerado escolhe serviços em contentores.

## Windows x64

Executa em PowerShell, na raiz do repositório:

```powershell
.\scripts\build.ps1
.\scripts\package-windows.ps1
.\scripts\install.ps1 -NoBuild
jinit --version
```

O pacote `jinit-0.7.0-SNAPSHOT-windows-x64.zip` é uma app-image nativa criada por `jpackage`, com `jinit.exe` e runtime Java incluído. O instalador PowerShell copia a app-image para `%LOCALAPPDATA%\Programs\JInit`, cria o comando `jinit.cmd` e adiciona a pasta `bin` ao PATH do utilizador. Abre um novo terminal após a instalação.

Para remover:

```powershell
.\scripts\uninstall.ps1
```

A app-image tem de ser construída num Windows x64 com JDK 21+. Uma app-image criada em Linux não é executável no Windows. O ZIP inclui o executável e runtime; a instalação no PATH é feita pelo script PowerShell, não pelo ZIP sozinho.

## Linux

Compilar e executar:

```bash
./scripts/build.sh
java -jar dist/jinit.jar --version
java -jar dist/jinit.jar --help
```

Instalação por utilizador:

```bash
./scripts/install.sh
jinit --version
```

O instalador coloca o launcher em `~/.local/bin/jinit`, a app-image com runtime em `~/.local/lib/jinit/app` e acrescenta `~/.local/bin` ao `~/.bashrc` ou `~/.zshrc`. Se o tarball ainda não existir, tenta construí-lo com `scripts/package.sh` (JDK 21+ e `jpackage`). Depois da instalação, não precisas de Java separado no PATH. Para actualizar o terminal actual sem o fechar:

```bash
export PATH="$HOME/.local/bin:$PATH"
```

Para remover:

```bash
./scripts/uninstall.sh
```

## Testes e pacotes Linux

```bash
./scripts/test.sh
./scripts/package.sh
```

O empacotamento Linux cria:

- `dist/jinit-0.7.0-SNAPSHOT-linux.tar.gz` — app-image Linux com runtime Java incluído.
- `dist/jinit-0.7.0-SNAPSHOT-source.zip` — código-fonte, scripts e documentação.

Extrair e executar o pacote Linux:

```bash
tar -xzf dist/jinit-0.7.0-SNAPSHOT-linux.tar.gz
./jinit/bin/jinit --version
```

O tarball Linux e o ZIP Windows são específicos da plataforma/arquitectura em que foram construídos. Não copies a app-image Linux para Windows nem a app-image Windows para Linux.

## Instalação dos projectos gerados

- Com Docker activo, a configuração de aplicação é `src/main/resources/application.yml` e os serviços seleccionados são definidos em `compose.yaml`.
- Sem Docker, a configuração de aplicação é `src/main/resources/application.properties`; PostgreSQL, MySQL e Redis devem estar disponíveis externamente.
- A aplicação gerada inclui `mvnw` para Unix e `mvnw.cmd` para Windows.
- No Windows, usa `jinit start .` para validar o projecto, preparar o ambiente e executar `mvnw.cmd`.
- Nunca partilhes nem comites `.env`. Usa o script de bootstrap apropriado à plataforma para gerar segredos locais.

A geração de projectos necessita de acesso à Internet. A escolha de Docker apenas gera a infraestrutura e a configuração; para validar a ligação real a PostgreSQL, MySQL ou Redis, os serviços têm de ser iniciados e testados no ambiente de destino.
