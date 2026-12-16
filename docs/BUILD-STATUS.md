# JInit 1.1.0-SNAPSHOT — estado de desenvolvimento

Data da auditoria: 16-12-2026 | Branch: `feat/1.1.0-terminal-ux`

## Estado

A versão 1.1.0 está em desenvolvimento. Não existe tag nem GitHub Release 1.1.0 publicada. As alterações ficam isoladas na branch de trabalho; a `main` não é modificada.

## Auditoria da linha de base

- Último commit da branch de hardening usada como base: `50a76f8` (14-12-2026), ajuste ao caminho do relatório OWASP ZAP.
- Na CI #49246787513, os testes Maven, o self-test, a geração/compilação do projecto com todos os módulos e o smoke test PostgreSQL/Redis passaram. O smoke test registou 200 pedidos, 0 falhas, concorrência 20 e p95 de 394,6 ms.
- A matriz Windows/JDK 21 e Windows/JDK 25 passou; Linux/JDK 25 passou.
- Linux/JDK 21 falhou no passo ZAP: o container não conseguiu escrever `/zap/wrk/zap.yaml` no volume montado. O relatório HTML não foi produzido. O workflow de segurança associado passou.
- A branch UX anterior passou CI #48882025162 e security #48882025236, mas ainda não estava integrada na branch de hardening.

## Alterações em 1.1.0-SNAPSHOT

- Recupera paginação, pesquisa e selecção acumulada dos menus interactivos.
- Limita as linhas à largura útil do terminal e usa fallback numerado quando não há TTY/ANSI.
- Obtém dependências adicionais do catálogo oficial do Spring Initializr para a versão Spring Boot escolhida.
- Não lista dependências já incluídas por base de dados, autenticação ou módulos. Quando `data-jpa` não está incluída, pode ser pesquisada/seleccionada; a escolha obriga a configurar PostgreSQL, MySQL ou H2.
- Normaliza o Maven Wrapper dos projectos gerados para Apache Maven 3.10.3 através do Maven Central, com validação de caminhos e propriedades.
- Acrescenta testes de regressão e corrige as permissões do volume temporário usado pelo ZAP.

## Gates antes da release

1. CI Linux/Windows com Java 21 e 25 totalmente verde, incluindo artefacto ZAP.
2. Teste manual do wizard em terminal Linux real e Windows PowerShell, com pesquisa, paginação, redimensionamento e selecção de dependências.
3. Gerar projectos com PostgreSQL, H2 e sem base de dados; verificar JPA automático/manual, Lombok/MapStruct e build Maven.
4. Rever relatório de segurança, instaladores, checksums e documentação em português/inglês.
5. Só depois criar uma pré-release para utilizadores externos. A release estável depende do feedback e das correcções.

## Limitações conhecidas

- A nova branch ainda precisa da execução completa da CI após os últimos commits. A primeira execução 1.1 passou 181 testes JUnit (0 falhas, 0 erros, 1 ignorado), mas o projecto de integração falhou ao descarregar o Maven 3.10.2 durante `./mvnw verify`; a etapa ZAP não arrancou por depender desse passo.
- O scan ZAP é passivo e não substitui um pentest independente.
- Alguns módulos continuam a ser scaffolds/contratos, conforme `docs/SECURITY-SCOPE.md` e `docs/OWASP-COVERAGE.md`.
- A validação automatizada não substitui os testes manuais em terminais reais.
