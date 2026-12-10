# JInit v1.0.0-rc.2 — Guia de teste manual (Linux, proprietário)

Candidato a release: `v1.0.0-rc.2` (pré-release). **Não é a versão estável.**
A publicação de `v1.0.0` só acontece depois deste teste e do teste Windows
do professor passarem.

> **Acesso:** o repositório está **privado**. Descarregar assets de uma
> release privada exige sessão GitHub com acesso ou um token de leitura
> (`JINIT_GITHUB_TOKEN`). Sem acesso, pede os ficheiros ao proprietário por
> outro canal — nunca partilhes tokens em comandos públicos.

## Assets esperados

- `jinit-1.0.0-rc.2-linux.tar.gz`
- `jinit-1.0.0-rc.2-windows-x64.zip`
- `jinit-1.0.0-rc.2-source.zip`
- `SHA256SUMS.txt`

## Procedimento

| # | Passo | Comando / acção | Resultado esperado | OK? | Notas |
|---|---|---|---|---|---|
| 1 | Descarregar assets | `gh release download v1.0.0-rc.2 --dir /tmp/jinit-rc` (ou pela UI) | 4 ficheiros descarregados | ☐ | |
| 2 | Verificar checksums | `cd /tmp/jinit-rc && sha256sum -c SHA256SUMS.txt` | todos `OK` | ☐ | |
| 3 | Instalar | `unzip jinit-1.0.0-rc.2-source.zip -d /tmp/jinit-rc/src && mkdir -p /tmp/jinit-rc/src/dist && cp jinit-1.0.0-rc.2-linux.tar.gz /tmp/jinit-rc/src/dist/ && cd /tmp/jinit-rc/src && bash scripts/install.sh && export PATH="$HOME/.local/bin:$PATH"` | `jinit --version` responde `1.0.0-rc.2` | ☐ | |
| 3b | Nota update | — | `jinit update` só existe no launcher instalado (`~/.local/bin/jinit`); o binário directo da app-image não o conhece | ☐ | |
| 4 | Versão e ajuda | `jinit --version` · `jinit --help` | versão `1.0.0-rc.2`; ajuda em PT/EN conforme `--lang` | ☐ | |
| 5 | Self-test | `jinit self-test` | todas as verificações PASS | ☐ | |
| 6 | Criação interactiva | `jinit --lang pt create` num directório temporário | projecto gerado sem erros | ☐ | |
| 7 | Criação não interactiva | exemplo do `README.md` (`--non-interactive … --architecture modular`) | projecto gerado | ☐ | |
| 8 | Arquitecturas | repetir (7) com `layered`, `hexagonal`, `clean`, `modular` | 4 projectos; estrutura coerente | ☐ | |
| 9 | Compilar gerado | `cd <projecto> && ./scripts/bootstrap-env.sh && set -a && . ./.env && set +a && ./mvnw verify` | BUILD SUCCESS | ☐ | |
| 10 | Doctor | `jinit doctor <projecto>` | sem erros bloqueantes | ☐ | |
| 11 | Start (simulação) | `jinit start <projecto> --dry-run` | plano impresso, nada alterado | ☐ | |
| 12 | Update (canal estável) | `jinit update` | sem nova versão estável: não descarrega RC nem altera a instalação | ☐ | |
| 13 | Update RC (opcional) | `JINIT_RELEASE_API=https://api.github.com/repos/BleyneAlviza/Jinit/releases/tags/v1.0.0-rc.2 jinit update` | actualiza para `1.0.0-rc.2` com checksum verificado | ☐ | |
| 14 | Desinstalar | `bash scripts/uninstall.sh` (na app-image) | `jinit` deixa de existir no PATH | ☐ | |

## Registo

- Sistema operativo / versão: ______________________
- JDK do sistema (se aplicável): ______________________
- Falhas encontradas: ______________________
- Conclusão: ☐ PASS ☐ FAIL — Assinatura/data: ______________________
