# Integração Spring Initializr

O JInit consulta os metadados do serviço oficial `https://start.spring.io` e descarrega o ZIP base através de `starter.zip`.

Endpoints usados actualmente:

- `GET /metadata/client`: catálogo completo de metadados suportados.
- `GET /dependencies?bootVersion=<versão>`: dependências para a versão seleccionada de Spring Boot.
- `GET /starter.zip?<parâmetros>`: geração do projecto inicial.

O cliente envia `User-Agent`, timeout, limite de tamanho e valida que a resposta de geração é um ZIP. O ZIP é extraído com limites de entradas/tamanho e protecção contra ZIP Slip. Metadados podem ser guardados em cache local durante uma hora; o fallback só é possível quando existe cache válida.

A disponibilidade de versões e dependências depende do serviço remoto. Não codifique versões Java, Spring Boot ou IDs de dependências como se fossem permanentemente suportados. A lista válida deve vir dos metadados em runtime.
