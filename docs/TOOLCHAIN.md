# Gestão de versões Java e Spring Boot

O JInit separa três conceitos:

1. **Runtime que executa o JInit** — exige Java 21 ou superior; para executar um JAR não é obrigatório instalar o compilador.
2. **JDK usado para compilar** — detectado através de `javac`, `JAVA_HOME` e pastas conhecidas; a versão necessária depende do projecto que será compilado.
3. **Java-alvo do projecto gerado** — escolhido pelo utilizador entre as versões que o Spring Initializr anuncia no momento.

A versão Spring Boot também vem dos metadados oficiais do Spring Initializr. O JInit não mantém uma lista fixa de versões Boot.

O JDK que compila um projecto gerado não tem de ser Java 21. O `doctor` avalia separadamente o runtime do JInit (21+) e compara o `javac` disponível com o `javaVersion` guardado no manifesto do projecto. Por exemplo, um projecto com alvo Java 17 pode ser compilado com JDK 17, mesmo quando o JInit está a correr num runtime Java 21 ou superior.

## Consultar versões e recomendações

```bash
jinit versions
jinit java current
jinit java list
```

O comando `jinit versions` apresenta as versões Java/Spring Boot actualmente suportadas pelo Initializr, a predefinição Spring Boot escolhida pelo próprio serviço e a recomendação Java do JInit. A recomendação Java é a versão LTS mais recente que também consta do catálogo suportado pelo Initializr. Se a API Adoptium estiver indisponível, o JInit usa uma lista LTS de fallback e assinala quando os metadados do Initializr vieram da cache.

O assistente de criação marca a LTS recomendada e o JDK detectado localmente. Quando o JDK instalado é suportado, fica seleccionado por omissão; o utilizador pode escolher outra versão sem ser obrigado a instalar imediatamente o JDK correspondente.

## Instalar JDKs por utilizador

O gestor utiliza SDKMAN para instalar versões sem substituir o Java do sistema e sem `sudo`. Instala o SDKMAN uma vez, seguindo as instruções oficiais em <https://sdkman.io/install/>.

```bash
jinit java list
jinit java install 25-tem
jinit java current
```

`25-tem` é um exemplo de identificador SDKMAN, não um número universal. Consulta `jinit java list` e copia o identificador exacto do catálogo remoto. O comando de instalação valida a entrada e executa o SDKMAN; não executa código arbitrário fornecido pelo utilizador.

## Fixar Java por projecto

Depois de instalar o candidato:

```bash
cd ./meu-projecto
jinit java pin 25-tem .
sdk env
```

O comando cria `.sdkmanrc` no directório do projecto. Se já existir uma configuração diferente, o JInit não a substitui automaticamente. Para activar a troca automática ao entrar na pasta, configura `sdkman_auto_env` nas opções do SDKMAN.

O JInit não pode alterar a variável `JAVA_HOME` do terminal pai depois de terminar. Por isso, o comando `pin` grava a configuração do projecto e o utilizador activa-a com `sdk env`.

## Seleccionar versões durante a geração

O assistente apresenta os catálogos em tempo real. Também podes indicar as versões explicitamente:

```bash
jinit create --non-interactive --name api --package ao.demo.api \
  --java 21 --spring-boot 4.2.0 --project-language pt
```

Consulta sempre `jinit versions` antes de usar exemplos com versões fixas. O JInit valida ambas as escolhas contra os metadados obtidos antes de descarregar o ZIP.

## Idiomas e convenções

`--lang pt|en` define o idioma da interface JInit. `--project-language pt|en` define a língua da documentação e das instruções geradas. Os nomes de pastas, packages, classes, métodos e identificadores técnicos permanecem em inglês por convenção Java/Spring; não são traduzidos.
