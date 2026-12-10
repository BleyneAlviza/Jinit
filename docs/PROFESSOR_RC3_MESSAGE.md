# Mensagem para o professor — teste manual Windows do JInit

Texto pronto a enviar. O repositório é público: o professor descarrega
directamente da página de Releases, sem conta nem credenciais de ninguém.
Se a Release `v1.0.0-rc.3` ainda não existir (workflow por reexecutar após
billing da conta GitHub), anexar o ZIP interino verificado indicado abaixo.

---

Caro professor,

O JInit está disponível para teste manual em Windows. É um inicializador de
projectos Spring Boot, distribuído como executável com runtime Java incluído
(não é preciso instalar Java).

**Descarregar:** na página de Releases do repositório público, ficheiro
`jinit-1.0.0-rc.3-windows-x64.zip`. Se essa Release ainda não aparecer
(depende de uma reexecução do workflow em curso), segue em anexo o ZIP
`jinit-1.0.0-rc.2-windows-x64.zip` verificado — o código é o mesmo, muda só
a etiqueta de versão; regista no teu relatório qual dos dois testaste.

**Verificar o ficheiro (PowerShell):**

```powershell
Get-FileHash .\jinit-1.0.0-rc.3-windows-x64.zip -Algorithm SHA256
```

Comparar com o valor do mesmo nome de ficheiro em `SHA256SUMS.txt` na
Release. Se divergir, o ficheiro está corrompido — avisa-me e reenvio.

**Instalar e testar (cerca de 15 minutos):**

1. Extrair: `Expand-Archive .\jinit-1.0.0-rc.3-windows-x64.zip -DestinationPath C:\JInitRC\app -Force`
2. Adicionar ao PATH e abrir terminal novo:
   ```powershell
   $p = [Environment]::GetEnvironmentVariable("Path","User"); [Environment]::SetEnvironmentVariable("Path", "$p;C:\JInitRC\app", "User")
   ```
3. `jinit --version` → esperado `jinit 1.0.0-rc.3` (ou `1.0.0-rc.2` no ZIP interino)
4. `jinit self-test` → todas as verificações PASS
5. Gerar um projecto: `jinit --lang en create` (directório temporário)
6. Compilar o projecto gerado: `.\scripts\bootstrap-env.ps1`, carregar as
   variáveis do `.env`, depois `.\mvnw.cmd verify`
7. Desafio de segurança (opcional): se um `mvnw.cmd` for uma junction para
   fora da pasta do projecto, `jinit start <projecto>` deve **rejeitar** a
   execução. Não contornes a rejeição; regista apenas o resultado.

Guia completo passo a passo: `docs/RC_TESTING_WINDOWS.md` no repositório.

Obrigado pelo teste — resume só: versão do Windows, passos que passaram/
falharam e qualquer mensagem de erro exacta (incluindo avisos do
SmartScreen/Defender, se aparecerem; não desactives o antivírus).

---

## Nota para o proprietário (não enviar)

- Ordem de envio: (1) confirmar billing resolvido e reexecutar o run
  `48662668327`; (2) verificar os 4 assets rc3; (3) enviar esta mensagem com
  link directo da Release. Até lá, o bundle interino em
  `target/rc3-professor/` contém o ZIP rc.2 verificado, devidamente rotulado
  — nunca renomear rc2 para rc3.
- A versão estável `1.0.0` só será publicada depois deste teste e do teste
  Linux do proprietário.
