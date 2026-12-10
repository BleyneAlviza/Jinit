# Mensagem para o professor — JInit v1.0.0-rc.3 (teste manual Windows)

Texto pronto a enviar (o proprietário deve anexar o ficheiro ZIP indicado,
porque o repositório é privado e os downloads do GitHub exigem acesso):

---

Caro professor,

Envio em anexo o ficheiro **`jinit-1.0.0-rc.3-windows-x64.zip`** para teste
manual do JInit, um inicializador de projectos Spring Boot.

**Acesso ao GitHub:** o repositório está privado, por isso não conseguirás
descarregar este ficheiro directamente do GitHub sem uma conta com acesso
ao repositório. Por esse motivo o ZIP segue em anexo a esta mensagem.
Não uses credenciais de outras pessoas para aceder ao repositório.

**Verificar o ficheiro (PowerShell):**

```powershell
Get-FileHash .\jinit-1.0.0-rc.3-windows-x64.zip -Algorithm SHA256
```

O resultado deve ser igual ao valor publicado em `SHA256SUMS.txt` na Release
Candidate. Se divergir, o ficheiro está corrompido — avisa-me e reenvio.

**Instalar e testar (aprox. 15 minutos):**

1. Extrair o ZIP: `Expand-Archive .\jinit-1.0.0-rc.3-windows-x64.zip -DestinationPath C:\JInitRC\app -Force`
2. Adicionar `C:\JInitRC\app` ao PATH do utilizador e abrir um terminal novo:
   ```powershell
   $p = [Environment]::GetEnvironmentVariable("Path","User"); [Environment]::SetEnvironmentVariable("Path", "$p;C:\JInitRC\app", "User")
   ```
3. `jinit --version` → esperado: `jinit 1.0.0-rc.3`
4. `jinit self-test` → esperado: todas as verificações PASS
5. Gerar um projecto: `jinit --lang en create` (directório temporário)
6. Compilar o projecto gerado: `.\scripts\bootstrap-env.ps1` e `.\mvnw.cmd verify`
7. (Opcional) Desafio de segurança: se `jinit start <projecto>` encontrar um
   `mvnw.cmd` que seja uma junction para fora da pasta do projecto, deve
   **rejeitar** a execução. Não contornes a rejeição; só regista o resultado.

Guia completo com tabela de registo passo a passo:
`docs/RC_TESTING_WINDOWS.md` na Release Candidate (se tiveres acesso) ou
pede-mo e envio.

Obrigado pelo teste — resume só: sistema Windows usado, passos que passaram/
falharam e qualquer mensagem de erro exacta.

---

## Nota para o proprietário (não enviar)

- Enviar por canal privado: `jinit-1.0.0-rc.3-windows-x64.zip` +
  `SHA256SUMS.txt` (273–289 bytes) para comparação.
- Não tornar o repositório público nem convidar colaboradores sem decisão
  explícita. Se o professor passar a ter acesso ao GitHub, os downloads
  directos funcionam a partir da página da Release Candidate.
- A versão estável `1.0.0` só será publicada depois deste teste e do teste
  Linux do proprietário.
