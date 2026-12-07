# Segurança de palavras-passe

A geração de autenticação usa `PasswordEncoder` do Spring Security e `DelegatingPasswordEncoder`, permitindo identificar o algoritmo no hash e preparar migrações futuras.

Opções actuais:

- BCrypt, com strength configurável dentro do intervalo validado pelo JInit.
- Argon2id, quando escolhido na criação, com o provider criptográfico adicional necessário.

As palavras-passe são codificadas antes da persistência. O valor original não é guardado nem incluído nos logs. O encoder verifica hashes através da abstracção Spring Security.

A configuração `jinit.security.authentication.rehash-on-success` controla a actualização do hash após login bem-sucedido quando `PasswordEncoder.upgradeEncoding()` indica que é necessário. Não altere parâmetros de custo em produção sem avaliar o impacto de CPU e memória.

Não implemente hashing manual, não use SHA-256 simples para palavras-passe e não reutilize segredos de teste em produção.
