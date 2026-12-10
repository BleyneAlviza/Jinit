# JInit v1.0.0-rc.2 — Guia de teste manual (Windows, professor)

Candidato a release: `v1.0.0-rc.2` (pré-release). **Não é a versão estável.**
A publicação de `v1.0.0` só acontece depois deste teste e do teste Linux do
proprietário passarem.

> **Acesso:** o repositório está **privado**. Descarregar assets de uma
> release privada exige uma conta GitHub com acesso ao repositório (o
> proprietário pode convidar-te ou enviar os ficheiros por outro canal).
> Websites de download anónimo não funcionam com repositórios privados.
> Nunca uses as credenciais do proprietário.

## Assets esperados

- `jinit-1.0.0-rc.2-linux.tar.gz` (apenas para referência)
- `jinit-1.0.0-rc.2-windows-x64.zip` ← usar este
- `jinit-1.0.0-rc.2-source.zip`
- `SHA256SUMS.txt`

## Procedimento (PowerShell)

| # | Passo | Comando / acção | Resultado esperado | OK? | Notas |
|---|---|---|---|---|---|
| 1 | Descarregar assets | UI do GitHub ou `gh release download v1.0.0-rc.2` | 4 ficheiros descarregados | ☐ | |
| 2 | Verificar checksums | `Get-FileHash jinit-1.0.0-rc.2-windows-x64.zip -Algorithm SHA256` e comparar com `SHA256SUMS.txt` | hashes iguais | ☐ | |
| 3 | Extrair e instalar | `Expand-Archive jinit-1.0.0-rc.2-source.zip -DestinationPath C:\JInitRC\src`; `New-Item -ItemType Directory -Force C:\JInitRC\src\dist`; `Expand-Archive jinit-1.0.0-rc.2-windows-x64.zip -DestinationPath C:\JInitRC\src\dist`; depois `cd C:\JInitRC\src; .\scripts\install.ps1 -NoBuild` | instalação em `%LOCALAPPDATA%\Programs\JInit` com shim `jinit.cmd` | ☐ | |
| 4 | PATH e arranque | abrir terminal **novo**, `jinit --version` · `jinit --help` | versão `1.0.0-rc.2` | ☐ | |
| 5 | Self-test | `jinit self-test` | todas as verificações PASS | ☐ | |
| 6 | Criação interactiva | `jinit --lang en create` num directório temporário | projecto gerado sem erros | ☐ | |
| 7 | Criação não interactiva | exemplo do `README.en.md` (`--non-interactive …`) | projecto gerado | ☐ | |
| 8 | Arquitecturas | repetir (7) com `layered`, `hexagonal`, `clean`, `modular` | 4 projectos; estrutura coerente | ☐ | |
| 9 | Compilar gerado | `cd <projecto>; .\scripts\bootstrap-env.ps1; .\mvnw.cmd verify` (com variáveis do `.env` carregadas) | BUILD SUCCESS | ☐ | |
| 10 | Doctor | `jinit doctor <projecto>` | sem erros bloqueantes | ☐ | |
| 11 | Start (simulação) | `jinit start <projecto> --dry-run` | plano impresso, nada alterado | ☐ | |
| 12 | Update (canal estável) | `jinit update` | sem nova versão estável: não descarrega RC nem altera a instalação | ☐ | |
| 13 | Desinstalar | `C:\JInitRC\src\scripts\uninstall.ps1` | `jinit` deixa de existir no PATH | ☐ | |

Notas Windows específicas:

- `jinit update` só existe através do shim instalado (`jinit.cmd`); correr `jinit.exe update` directamente dá "unknown command" — comportamento esperado.
- Scripts simbólicos/junctions: um `mvnw.cmd` que seja uma junction para
  fora da pasta do projecto deve ser **rejeitado** por `jinit start`
  (teste de segurança do RC). Não contornes esta rejeição.
- Se o Windows SmartScreen/Defender bloquear o executável descarregado,
  regista a mensagem exacta em Notas — não desactives o antivírus.

## Registo

- Versão do Windows: ______________________
- PowerShell: ______________________
- Falhas encontradas: ______________________
- Conclusão: ☐ PASS ☐ FAIL — Assinatura/data: ______________________
