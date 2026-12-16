# Plano de lançamento — JInit 1.1.0

Estado: planeamento; a versão continua em `1.1.0-SNAPSHOT`.

## Gate técnico

- CI completa em Linux e Windows, Java 21 e 25.
- Testes de regressão de menus em modo TTY e fallback numerado.
- Geração e `mvnw verify` para combinações de dependências representativas.
- Verificação dos instaladores, actualizador, artefactos e SHA-256.
- Revisão de segurança e das funcionalidades documentadas como scaffold/contrato.

## Validação com utilizadores

- Publicar uma pré-release com instruções curtas de instalação e exemplos de criação.
- Pedir aos primeiros utilizadores para registar sistema operativo, terminal, JDK, opções seleccionadas e resultado de `mvnw verify`.
- Recolher bloqueios concretos: renderização, catálogo de dependências, geração, instalação e mensagens de erro.
- Converter feedback reproduzível em issues; priorizar falhas de geração/instalação antes de pedidos cosméticos.
- Não recolher tokens, ficheiros `.env`, passwords ou projectos privados nos relatórios.

## Divulgação

- Actualizar o README com demonstração curta do wizard, pesquisa do catálogo e exemplo de projecto gerado.
- Preparar um vídeo de 60–90 segundos e uma publicação com proposta, requisitos e limitações reais.
- Partilhar primeiro com comunidades Java/Spring Boot e desenvolvedores que possam testar a instalação.
- Manter a release estável condicionada aos resultados dos testes e ao feedback recebido.
