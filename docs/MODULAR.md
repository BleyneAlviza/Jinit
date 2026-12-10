# Arquitectura Modular no JInit — o que é (e o que não é)

## Resumo

A opção `--architecture modular` gera um **monólito Maven único** organizado
por packages: um package partilhado (`shared/SharedKernel`) e módulos
funcionais escolhidos separadamente no assistente. **Não é JPMS**: o projecto
gerado não contém `module-info.java` nem fronteiras de módulos Java
(`requires`/`exports`) aplicadas pelo compilador.

Isto é deliberado e documentado, não um descuido. Esta página explica porquê,
com a evidência recolhida, e como evoluir para JPMS real se for necessário.

## Porque não JPMS nas versões actuais

Experiência realizada sobre um projecto gerado completo (Spring Boot 4.2.0,
Java 21, todos os módulos opcionais, `mvn verify` verde com 35 testes):

1. Os JARs do Spring Boot 4.2 / Spring Framework 7 são **automatic modules**
   (`Automatic-Module-Name` nos manifests, **sem** `module-info.class`).
   Um `module-info.java` na aplicação exige declarar explicitamente 30+
   `requires` contra módulos automáticos transitivos (SLF4J, Jakarta Servlet,
   Nimbus JOSE/JWT, Spring Security crypto/OAuth2, Hibernate ORM, Jackson,
   …), e cada combinação de opções (Redis, OAuth2, mail, MapStruct/Lombok)
   altera essa lista.
2. Lombok (annotation processing), Surefire (patch-module para testes),
   Hibernate (bytecode/reflection) e o classloader do Spring Boot assumem o
   classpath (unnamed module). Forçar a aplicação para um named module exige
   `opens … to spring.core/spring.beans/org.hibernate.orm.core` extensivos e
   configuração cuidadosa de Surefire — com risco de regressão silenciosa em
   tempo de execução por cada nova combinação de dependências gerada.
3. O resultado seria frágil exatamente onde o JInit precisa de ser simples:
   gerar, compilar e arrancar em dezenas de combinações suportadas.

Por isso o JInit **não gera descritores JPMS decorativos** que não compilam
nem arrancam, e não descreve a arquitectura modular como JPMS em nenhuma UI,
README ou documentação.

## O que a arquitectura modular garante

- Fronteiras por package: código partilhado vive em `shared/`; módulos
  funcionais (pagamentos, webhooks, autenticação, …) vivem nos seus packages.
- Sem dependências forçadas: escolher `modular` não cria módulos de negócio
  opcionais por omissão.
- A mesma matriz de compilação das restantes arquitecturas (Java 21/25,
  Spring Boot do catálogo, H2/PostgreSQL/MySQL, Docker opcional).

O que **não** garante: encapsulamento imposto pelo compilador. Um package
pode importar outro módulo internamente; a disciplina é por convenção e por
revisão, não por `module-info`.

## Como evoluir para JPMS real (caminho futuro)

1. Dividir o projecto Maven em submódulos (um JAR por módulo funcional),
   mantendo a aplicação Spring Boot como módulo Maven final no classpath.
2. Dar `module-info.java` apenas aos JARs que **não** dependem de reflexão
   do Spring (domínio puro, clientes HTTP simples), com `requires`/`exports`
   mínimos e testados.
3. Manter a aplicação Spring Boot no unnamed module até o ecossistema
   (Spring, Hibernate) suportar named modules de forma estável — ou migrar
   gradualmente, módulo a módulo, com `mvn verify` verde em cada passo.

Quando esse suporte existir nas versões do catálogo, o gerador passa a emitir
descritores compilados e testados — nunca antes de serem verificados.

## English summary

`--architecture modular` generates a single Maven module organised by
packages (shared kernel plus functional modules). It is **not** JPMS: no
`module-info.java` is generated. Current Spring Boot 4.2 / Spring Framework 7
JARs are automatic modules without module descriptors, so a named-module
application would need 30+ explicit `requires` against transitive automatic
modules and breaks Lombok/Surefire/classpath conventions. JInit therefore
ships honest package-modular boundaries today and documents the migration
path to real JPMS above, instead of generating non-compiling descriptors.
