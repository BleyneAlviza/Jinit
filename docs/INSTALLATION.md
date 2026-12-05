# Instalação — jinit

## Linux (prioritário)

```bash
./scripts/build.sh
./scripts/install.sh
export PATH="$HOME/.local/bin:$PATH"
jinit --version
jinit --help
```

O instalador copia o JAR para `~/.local/lib/jinit/jinit.jar` e cria `~/.local/bin/jinit`. Não usa `sudo`. Para outro prefixo: `JINIT_PREFIX=/opt/jinit ./scripts/install.sh`.

Se `~/.local/bin` não estiver no PATH, o instalador mostra o comando `export` necessário. Adicione-o ao `~/.bashrc` para persistir.

Desinstalar:

```bash
./scripts/uninstall.sh
```

## Pacote Linux

```bash
./scripts/package.sh
```

Cria `dist/jinit-<versão>-linux.tar.gz` com uma imagem `jpackage` e mostra o SHA-256. Pode também gerar `.deb` quando `dpkg-deb`/`fakeroot` estão disponíveis; falha de `.deb` não invalida o tarball.

## Windows e macOS

Não foram construídos instaladores neste ambiente. O workflow `.github/workflows/release.yml` define uma matriz por sistema operativo; cada pacote deve ser compilado no runner correspondente. Não reivindicar `.msi`, `.pkg` ou `.dmg` sem execução real.

## Verificação pós-instalação

```bash
jinit --version
jinit --help
jinit config language
jinit doctor .
```
