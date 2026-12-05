# Investigação de colisão de nome — JINIT

**Data da pesquisa:** 2026-12-05
**Objectivo:** avaliar riscos de colisão do nome `JINIT` (`JInit`, `jinit`) antes de uma publicação pública.
**Importante:** este documento **não** é uma opinião jurídica nem uma autorização de uso de marca.

## Termos pesquisados

`JINIT`, `JInit`, `jinit`, `jinit initializer`, `jinit CLI`, `jinit Java`, `jinit npm`, `jinit PyPI`, `JINIT trademark`, `JINIT class 9 42`.

## Fontes consultadas

| Fonte | Resultado relevante |
|---|---|
| GitHub Search API (`q=jinit in:name`) | 282 repositórios com `jinit` no nome. Inclui `rootid/Jinit` (Java, "Java TODO"), `ScorpionJay/jinit` (node cli), `gov1999/jinit`, `jinitcode/JINIT`, `wlk-dev/jinit` (C), entre outros. |
| `git.ptrace.dev/public/jinit.git` | "Jai Init" — inicializador de projectos Jai com executável `bin/jinit`. Mesma categoria funcional (inicializador), linguagem diferente. |
| GitHub Gist `4e6dd9c4842d580f5ebb5f6df30ff76b` | Script `jinit` para clonar/instalar outro projecto (2018). |
| npm / PyPI / Maven Central (pesquisa indirecta) | Não foi encontrado pacote proeminente com o nome exacto `jinit`; foram encontrados projectos próximos (`jini`, `spring-init-cli`, `spring-initializr-cli`). Não é uma verificação exaustiva de registos. |
| WIPO Global Brand Database | Base global com milhões de registos; a pesquisa por nomes exactos/fuzzy/phonetic está disponível na interface, mas os termos de uso proíbem consultas automatizadas e scraping. Não foi possível extrair resultados automaticamente nesta sessão. |
| IAPI Angola (`https://iapi.gov.ao/`) | Não foi obtida resposta pesquisável por automação nesta sessão. É necessária pesquisa presencial ou via programa de pesquisa de direitos anteriores. |
| EUIPO / USPTO | Não foram executadas pesquisas automatizadas; os portais exigem fluxos interactivos. |

## Colisões identificadas

1. **Colisão de comando/executável:** `jinit` já é usado como nome de executável por Projectos distintos (Jai Init, script gist, repositórios C/Node). Em sistemas com múltiplas ferramentas instaladas pode haver ambiguidade no PATH.
2. **Colisão de categoria:** "Jai Init" é também um inicializador de projectos — risco de confusão funcional.
3. **Colisão de repositório:** existem dezenas de repositórios com nome exacto `jinit` ou `JInit` no GitHub.
4. **Marcas:** não foi possível confirmar nem excluir registos de marcas `JINIT` nas classes 9 (software) e 42 (serviços de desenvolvimento). A ausência de resultado num motor de busca **não** significa disponibilidade legal.

## Confiança e limitações

- **Alta confiança:** colisões em repositórios e nomes de executáveis (evidência directa via API e páginas públicas).
- **Baixa confiança:** disponibilidade legal da marca. Não houve acesso automatizado a IAPI, WIPO, EUIPO ou USPTO com resultados interpretáveis.
- Pesquisas de domínio e redes sociais não foram concluídas.
- O nome `jinit` é curto e foneticamente próximo de termos comuns (`Jini`, `JINIT`, `init`), o que aumenta o risco de confusão.

## Nomes alternativos sugeridos (none foi verificado legalmente)

1. **Alviz Forge** — alinha com a organização e transmite geração de projectos.
2. **SpringKraft** — evoca construção ("Kraft") de projectos Spring.
3. **BaseSegura** — reforça o princípio "secure by default" em português.
4. **KernelStart** — inicializador de bases de projecto.
5. **Luanda Forge** — identidade geográfica angolana distinta.
6. **SeedSpring** — semente de projectos Spring.

## Recomendação

- Manter `jinit` como nome interno e comando durante o desenvolvimento, pois está centralizado em `io.jinit.Brand` e nos scripts de instalação.
- **Antes de qualquer publicação pública**, realizar busca oficial de direitos anteriores na IAPI (Angola) e buscas manuais nas bases WIPO/EUIPO/USPTO para as classes 9 e 42, além de verificar domínios e nomes de utilizador.
- Se surgir conflito, mudar `Brand.NAME`, `Brand.COMMAND` e os scripts de instalação — não é necessário reescrever a aplicação.
- Não alterar o nome do repositório, do executável ou da marca pública sem aprovação do proprietário.
