# Instalação do JInit

## Windows (0.7.0-SNAPSHOT)

Em PowerShell, na raiz do repositório:

```powershell
.\\scripts\\package-windows.ps1
.\\scripts\\install.ps1
jinit --version
```

O pacote `jinit-0.7.0-SNAPSHOT-windows-x64.zip` é uma app-image criada por `jpackage`, com runtime Java incluído. A instalação é por utilizador em `%LOCALAPPDATA%\\Programs\\JInit`, cria o comando `jinit.cmd` e acrescenta a pasta `bin` ao PATH do utilizador. Abre um novo terminal depois da instalação. Para remover: `pwsh -File .\\scripts\\uninstall.ps1`.

A app-image tem de ser construída num Windows x64 com JDK 21+; uma app-image criada em Linux não é executável no Windows.


## Requisitos

- JDK 21 ou superior para compilar o JInit a partir do código-fonte.
- Runtime Java 21 ou superior (JRE ou JDK) para executar um JAR pré-compilado ou a instalação por utilizador.
- A distribuição Linux criada por `jpackage` inclui um runtime próprio e não exige Java instalado no sistema anfitrião.
- Acesso à Internet para gerar projectos através do Spring Initializr.
- Maven 3.9+ apenas para executar a suite JUnit do próprio JInit; os projectos gerados usam o Maven Wrapper.
- Docker é opcional e só é necessário quando o projecto gerado escolhe serviços em contentores.
- SDKMAN é opcional e só é necessário para `jinit java install` e `jinit java pin`.

## Linux: execução a partir do código-fonte

```bash
./scripts/build.sh
java -jar dist/jinit.jar --version
```

`scripts/build.sh` compila com `javac --release 21`, cria `dist/jinit.jar` e executa o self-test offline. Para compilar e testar tudo:

```bash
./scripts/test.sh
```

## Linux: instalação por utilizador

```bash
./scripts/build.sh
./scripts/install.sh
export PATH="$HOME/.local/bin:$PATH"
jinit --version
```

O instalador coloca o launcher em `~/.local/bin/jinit` e o JAR em `~/.local/lib/jinit`. Adiciona `~/.local/bin` ao PATH permanentemente no perfil da shell, se necessário. Para remover:

```bash
./scripts/uninstall.sh
```

## Distribuição empacotada

`./scripts/package.sh` produz exactamente dois artefactos em `dist/`:

| Artefacto | Conteúdo |
|---|---|
| `jinit-0.6.0-SNAPSHOT-linux.tar.gz` | Launcher `jinit`, JAR e runtime Java incluído para Linux |
| `jinit-0.6.0-SNAPSHOT-source.zip` | Código-fonte, scripts, testes e documentação |

O tarball `jpackage` inclui o runtime da plataforma/arquitectura onde foi construído. Não é um binário universal para Windows/macOS nem um pacote Android.

### Executar a distribuição Linux

```bash
tar -xzf jinit-0.6.0-SNAPSHOT-linux.tar.gz
./jinit/bin/jinit --version
./jinit/bin/jinit --help
./jinit/bin/jinit self-test
```

O launcher extraído já tem permissão de execução. Se um processo de transferência perder as permissões Unix, executa `chmod +x jinit/bin/jinit`.

### Compilar a partir do pacote de código-fonte

```bash
unzip jinit-0.6.0-SNAPSHOT-source.zip -d jinit-source
cd jinit-source
./scripts/build.sh
./scripts/test.sh
./scripts/package.sh
```

Os scripts `bin/jinit`, `scripts/build.sh`, `scripts/test.sh` e `scripts/package.sh` mantêm permissão de execução no ZIP. O pacote não contém `.env`, `dist/`, `build/`, `target/` nem metadados Git.

## Verificação feita no empacotamento

O script de empacotamento aborta se alguma destas condições falhar:

1. o tarball Linux não contém `jinit/bin/jinit` executável ou o launcher não responde a `--version`;
2. o ZIP de código-fonte não contém `bin/jinit`, `scripts/build.sh` e `scripts/package.sh` executáveis;
3. faltam `pom.xml` ou `src/main/java/io/jinit/JInit.java`;
4. qualquer um dos arquivos contém uma entrada `.env`.

Durante a validação de 0.5.0-SNAPSHOT, o ZIP foi ainda extraído para uma pasta temporária e reconstruído com `scripts/build.sh`, que executou as 63 verificações do self-test. Na CI da versão 0.5.2, `scripts/package.sh` também foi executado em Temurin JDK 21 e 25; em ambos os ambientes, os dois arquivos foram criados, extraídos e verificados com sucesso. Os hashes SHA-256 são impressos no final do empacotamento, mas não são distribuídos num ficheiro separado.
