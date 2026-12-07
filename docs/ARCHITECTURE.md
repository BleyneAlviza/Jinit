# Arquitecturas geradas

O JInit fornece templates para `layered`, `hexagonal`, `clean` e `modular`.

- Layered: separa apresentação, serviços e persistência em módulos/pacotes.
- Hexagonal: demonstra portas de entrada/saída e adaptadores para o caso de exemplo de health.
- Clean: separa domínio, casos de uso, apresentação e infraestrutura para o caso de exemplo.
- Modular: organiza funcionalidades em módulos com APIs públicas explícitas.

**Nota de implementação:** a geração de autenticação partilha actualmente algumas classes de modelo anotadas com JPA e interfaces Spring Data em pacotes próprios. Embora os templates de exemplo de health demonstrem portas, a autenticação nas opções Hexagonal/Clean ainda não é uma separação completa do domínio face à persistência. Revise esta fronteira antes de adoptar uma interpretação estrita de Clean/Hexagonal em sistemas de grande dimensão.

A selecção da arquitectura altera a localização dos componentes gerados; não substitui revisão arquitectural do domínio específico da aplicação.
