# Guia da CLI — jinit

## Idioma

```bash
jinit --lang pt create
jinit --lang en create
JINIT_LANG=en jinit create
jinit config language
jinit config set language pt
```

Precedência: `--lang` → `JINIT_LANG` → preferência guardada → menu no primeiro arranque.

## Comandos

| Comando | Função |
|---|---|
| `jinit create` | Assistente com menus numerados |
| `jinit create --non-interactive --name ... --package ...` | Geração sem perguntas |
| `jinit doctor [pasta]` / `jinit verify [pasta]` | Validação estrutural, coerência e diagnóstico de ambiente |
| `jinit config language` | Mostra o idioma guardado |
| `jinit config set language pt\|en` | Guarda o idioma |
| `jinit self-test` | Testes locais sem internet |
| `jinit --version` | Versão |

## Menu interactivo

O assistente apresenta listas numeradas com descrições curtas e uma escolha predefinida:

- Arquitectura: `layered`, `hexagonal`, `clean`, `modular`.
- Base de dados: `postgres`, `h2`, `none`.
- Perfil de segurança: `development`, `standard`, `strict`, `custom`.
- Docker: `Sim` (predefinição) ou `Não`.

Próximos passos, limites de taxa, janela, bloqueio e BCrypt só são perguntados quando o utilizador escolhe `custom`. Para perfis predefinidos, o CLI mostra um resumo e aplica os valores do perfil.

Entradas inválidas mostram as opções válidas; Enter aceita a predefinição; não há ciclos recursivos de prompt.

## Opções não-interactivas

`--name`, `--package`, `--java`, `--architecture`, `--db`, `--docker`, `--security-profile`, `--rate-limit`, `--rate-limit-max`, `--rate-limit-window`, `--rate-limit-ban-duration`, `--rate-limit-fail-mode`, `--bcrypt-strength`, `--output`, `--non-interactive`, `--lang`.

Todas as opções de texto são normalizadas (remoção de espaços à esquerda/direita). Valores em branco usam a predefinição.

## Exemplo do fluxo relatado pelo utilizador

```bash
jinit --lang pt create --non-interactive \
  --name Lumi --package " lumi  " \
  --architecture layered --db postgres \
  --security-profile standard --bcrypt-strength 12 \
  --docker true --output .
```

`lumi` é aceite (package de segmento único) com aviso de estilo; não é feita pergunta adicional sobre rate limiting; o Compose gerado contém PostgreSQL e Redis.
