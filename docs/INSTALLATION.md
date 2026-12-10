# Instalação do JInit 1.0.0-SNAPSHOT

## Requisitos

- JDK 21+ para compilar o JInit e criar pacotes de plataforma.
- As app-images Linux e Windows incluem um runtime próprio; o utilizador final não precisa de instalar Java para executar o comando `jinit`.
- Acesso à Internet para consultar o Spring Initializr e GitHub Releases.
- Maven 3.9+ para correr a suite JUnit do repositório.
- Docker é opcional e só é necessário quando a configuração do projecto escolher serviços em contentores.

## Instalação a partir do repositório

### Linux

Na raiz do repositório:

```bash
bash scripts/build.sh
bash scripts/package.sh
bash scripts/install.sh
jinit --version
```

O instalador coloca o launcher em `~/.local/bin/jinit` e a app-image em `~/.local/lib/jinit/app`. Acrescenta o caminho ao perfil Bash/Zsh. Abre um novo terminal ou executa `export PATH="$HOME/.local/bin:$PATH"`.

### Windows x64

Em PowerShell, na raiz do repositório:

```powershell
.\scripts\build.ps1
.\scripts\package-windows.ps1
.\scripts\install.ps1 -NoBuild
jinit --version
```

O instalador copia a app-image (incluindo `jinit.exe` e runtime) para `%LOCALAPPDATA%\Programs\JInit`, cria `jinit.cmd` e acrescenta a pasta `bin` ao PATH do utilizador. Abre um novo terminal.

## Instalação remota por GitHub Release

Os scripts `scripts/install-remote.sh` e `scripts/install-remote.ps1` consultam a última GitHub Release, descarregam o pacote específico da plataforma, verificam SHA-256 e só depois instalam. Para isso, é necessário que exista uma Release publicada com:
- `jinit-<versão>-linux.tar.gz`;
- `jinit-<versão>-windows-x64.zip`;
- `SHA256SUMS.txt`.

Depois de o repositório e os Releases estarem públicos, os comandos de instalação poderão ser:

Linux:
```bash
curl -fsSL https://raw.githubusercontent.com/BleyneAlviza/Jinit/main/scripts/install-remote.sh | bash
```

Windows PowerShell:
```powershell
irm https://raw.githubusercontent.com/BleyneAlviza/Jinit/main/scripts/install-remote.ps1 | iex
```

**Atenção à visibilidade:** o repositório JInit está actualmente privado. Estes comandos públicos não funcionarão enquanto o repositório continuar privado. Para testar uma Release privada, o utilizador precisa de acesso ao repositório e de definir `JINIT_GITHUB_TOKEN` com permissão de leitura de Contents. Nunca coloques esse token num script partilhado ou num URL.

## Actualizar e remover

Depois de uma instalação através dos launchers preparados:

```bash
jinit update
```

No Windows, o mesmo comando chama o actualizador PowerShell fora do processo principal para permitir substituir os ficheiros em uso. Ambos os actualizadores consultam a última Release, verificam o SHA-256 e a versão do executável, rejeitam pacotes com caminhos ou ligações para fora da árvore de instalação, usam uma pasta temporária e mantêm uma cópia de recuperação durante a substituição. Se já estiveres na última versão, terminam sem descarregar nada. Em repositórios privados, o token (`JINIT_GITHUB_TOKEN`) é passado ao `curl` por um ficheiro de configuração temporário (permissões 600), nunca na linha de comandos. A actualização só é possível se houver uma Release publicada e acessível.

Para remover uma instalação local:

Linux:
```bash
bash scripts/uninstall.sh
```

Windows:
```powershell
.\scripts\uninstall.ps1
```

## CI e publicação de Releases

A CI executa `mvn clean verify`, self-tests, empacotamento e smoke tests de instalação/removal em Linux e Windows, com JDK 21 e 25. O workflow `.github/workflows/release.yml` publica os artefactos e checksums quando uma tag `v*` é criada após a aprovação da branch.

Não cries a tag `v1.0.0` enquanto os testes funcionais da versão final não estiverem aprovados.

## Geração dos projectos

- Docker activo gera `application.yml`, `compose.yaml` e Dockerfile.
- Docker desactivado gera `application.properties`; PostgreSQL, MySQL e Redis devem estar disponíveis externamente.
- A aplicação gerada inclui Maven Wrapper para Unix e Windows.
- Nunca partilhes nem comites `.env`; usa os scripts de bootstrap para gerar segredos locais.

A geração consulta o Spring Initializr. Os módulos Account Recovery, Resource Ownership e Supply Chain Security adicionam, respectivamente, tokens de recuperação de utilização única, contratos/checklists de autorização por propriedade e workflows de análise/actualização. A presença de um módulo no projecto não significa que integrações externas (pagamentos, SMTP, antivirus, KMS ou WebAuthn) estejam activas ou certificadas; configura o fornecedor e executa os testes de integração antes de produção.
