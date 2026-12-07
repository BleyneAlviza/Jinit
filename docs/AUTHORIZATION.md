# Autorização

O projecto gerado inclui `ROLE_USER` e `ROLE_ADMIN` como base. O registo público atribui sempre `ROLE_USER`; o DTO de registo não expõe um campo de roles. A autorização é aplicada no servidor com Spring Security e method security.

O endpoint de exemplo `GET /api/admin/ping` exige `ROLE_ADMIN`. Os roles são emitidos na claim JWT `roles` e convertidos para authorities sem o prefixo de scope.

Esta base não implementa gestão completa de roles, permissões por recurso ou políticas multi-tenant. Cada endpoint novo deve ter testes explícitos de acesso anónimo, utilizador comum, administrador e propriedade do recurso quando aplicável. Não confie em controlos de interface para proteger operações.
