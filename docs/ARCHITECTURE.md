# Arquitecturas geradas

O JInit fornece templates para `layered`, `hexagonal`, `clean` e `modular`.

- Layered: separa apresentação, serviços e persistência em módulos/pacotes.
- Hexagonal: demonstra portas de entrada/saída e adaptadores para o caso de exemplo de health.
- Clean: separa domínio, casos de uso, apresentação e infraestrutura para o caso de exemplo.
- Modular: organiza funcionalidades em módulos com APIs públicas explícitas.

**Fronteiras de autenticação:** nas arquitecturas Hexagonal e Clean, os modelos `AppUser` e `RefreshToken` são classes de domínio puras, sem anotações JPA ou Spring. As portas de saída `UserRepository` e `RefreshTokenRepository` vivem em `application.port.out`; as entidades JPA, repositórios Spring Data e adaptadores de persistência ficam na infraestrutura. Os controladores dependem de serviços de aplicação, nunca de repositórios. O teste estrutural gerado verifica que o domínio não importa JPA/Spring e que a aplicação não importa a infraestrutura. Layered e Modular mantêm os modelos JPA dentro dos respectivos módulos, por serem estilos mais orientados a camadas.

A selecção da arquitectura altera a localização dos componentes gerados; não substitui revisão arquitectural do domínio específico da aplicação.


## Estrutura interna do inicializador

O código da CLI foi separado por responsabilidade para manter os pontos de entrada pequenos e evitar que templates de código gerado fiquem misturados com a lógica de execução.

- **JInit**: entrada da aplicação, encaminhamento de comandos e coordenação do fluxo de geração/arranque. Deve permanecer uma fachada; novas regras de configuração não devem ser acrescentadas directamente aqui.
- **ProjectConfigBuilder**: opções da CLI, assistente interactivo, construção e validação de ProjectConfig, catálogo de dependências e parâmetros enviados ao Initializr.
- **InitializrClient / InitializrMetadataService**: acesso HTTP, cache, metadados, validação e extracção segura do starter ZIP.
- **ProjectTemplates**: YAML, Docker, scripts e ficheiros de configuração do projecto gerado.
- **ProjectDocumentationTemplates**: README, guias, instruções para agentes, manifesto e documentação de segurança gerada.
- **SecurityTemplates**: configuração Spring Security, controladores de exemplo e tratamento de erros gerados.
- **JwtTemplates / RateLimitTemplates**: templates independentes de emissão/validação/rotação JWT e de limitação de pedidos.
- **SecurityStructureTemplates**: testes estruturais de segurança que são escritos no projecto gerado.
- **AuthenticationGenerator**: orquestra a escrita dos ficheiros de autenticação; delega o conteúdo em AuthenticationModelTemplates, AuthenticationFlowTemplates e AuthenticationTestTemplates.
- **SelfTestRunner**: autotestes offline da CLI e dos ficheiros gerados.
- **Doctor**: diagnósticos do ambiente e do projecto. Redis é validado por PING/PONG; PostgreSQL é apenas verificado por porta TCP.

### Regras de manutenção

1. A lógica de negócio/configuração deve ficar em classes de serviço ou domínio, não em templates de texto.
2. Cada nova família de templates deve ter classe própria, sem aumentar JInit ou AuthenticationGenerator.
3. Ao mover um método, preservar nomes/contratos usados por testes até ser seguro alterar os consumidores.
4. Mudanças no gerador devem manter testes de estrutura e, sempre que possível, testar também um projecto Spring Boot gerado de ponta a ponta.
