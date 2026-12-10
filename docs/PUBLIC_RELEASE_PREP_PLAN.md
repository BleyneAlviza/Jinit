# JInit — Plano de preparação para repositório público e validação RC3

Data: 2026-12-11 · Repo: `BleyneAlviza/Jinit` · Branch alvo: `feat/1.0.0`
HEAD inspeccionado: `a7fd3d2ebd364dc20566e4c9d6b6d7a66866ab16` (limpo, == origin)
Código validado: `112b50116100bacc56a8f6874c5260d83a759071` (CI 48658196603 ✓, security 48658196665 ✓)

## Estado actual verificado

- Repo **PRIVATE**, branch por omissão `main`. `main` já contém `112b501` via PR #3
  (merge `92f21b8`); `feat/1.0.0` está 1 commit à frente de `origin/main` (`a7fd3d2`, só docs).
- Tags: `v1.0.0-rc.1` (superseded, sem release), `v1.0.0-rc.2` (pré-release publicada, 4 assets verificados),
  `v1.0.0-rc.3` (tag existe; **release não existe**).
- Run bloqueado `48662668327`: attempt 2 (re-run 2026-12-10T23:28Z), jobs nunca arrancaram por billing da conta.
- Protecção: `feat/1.0.0` tem 7 checks obrigatórios reais, sem force-push/deleção. `main` **sem protecção** (404). Sem rulesets.
- PRs abertos: 6 Dependabot (#4–#9: actions v7/v8, maven plugins, JUnit 6.1.3). **Não fazer merge automático.**
- Auditoria de privacidade: sem tokens/“.env”/outputs tracked; 1 path local em doc histórica;
  email do autor (`alvizamarcelino7@gmail.com`) em 328 commits + metadados das 3 tags (histórico imutável sem rewrite aprovado).

## Tarefas — SAFE TO EXECUTE IMMEDIATELY

| # | Task | Reason | Files/resources | Risk | Validation | Expected result |
|---|---|---|---|---|---|---|
| S1 | Remover path local `/home/alviza-bleyne/...` (1 linha) + banner "documento histórico" | Path da máquina do autor não deve ser público | `docs/RELEASE_1.0.0_EXECUTION_PLAN.md:18` | Baixo | `git grep alviza-bleyne` vazio | Zero ocorrências tracked |
| S2 | Corrigir docs de visibilidade/RC: READMEs (PT/EN), INSTALLATION, guias RC, mensagem professor, BUILD-STATUS, CHANGELOG | Docs dizem "privado/sem release" — falso após flip+publicação; sem claims de rc3 publicado antes de existir | `README.md`, `README.en.md`, `docs/INSTALLATION.md`, `docs/RC_TESTING_*.md`, `docs/PROFESSOR_RC3_MESSAGE.md`, `docs/BUILD-STATUS.md`, `docs/CHANGELOG.md` | Baixo | Grep "privado/private" só em contexto histórico correcto; links só de releases existentes | PT/EN consistentes; professor sem credenciais do dono |
| S3 | Identidade git futura via noreply (config local) |Commits futuros não devem expor o email pessoal | `git config user.email` (local, não tracked) | Baixo | `git config --get user.email` | noreply `252052987+BleyneAlviza@users.noreply.github.com` |
| S4 | Aplicar em `main` a mesma protecção da `feat/1.0.0` | `main` desprotegida recebeu merge sem checks obrigatórios | API branches/main/protection |Baixo-Médio (merge futuro exige checks verdes) | GET protection main | 7 checks, sem force/deleção |
| S5 | Suite local completa + contagem real | Confirmar contagem actual (não copiar 166) | `mvn clean verify`, `scripts/test-update.sh` | Baixo | Output Surefire | Contagem real registada, 0 falhas |
| S6 | Commit + push normal em `feat/1.0.0` (sem force) | Entregar limpeza/docs antes do flip | branch feat/1.0.0 | Baixo | `git status`, rev-parse == origin | Remote actualizado |
| S7 | Flip de visibilidade para PUBLIC (autorizado pelo dono) | Objectivo desta sessão | `gh repo edit --visibility public` | **Médio-Alto (irreversível na prática p/ histórico)** | `gh repo view --json visibility` == PUBLIC | Repo público |
| S8 | Bundle do professor actualizado em `target/` (mensagem + ZIP interino rotulado rc.2 se rc3 indisponível) | Enviar ZIP manualmente é o fallback honesto | `target/rc3-professor/` | Baixo | Listing + SHA do ZIP | Bundle correcto sem renomear rc2→rc3 |

## Tarefas — REQUIRES GITHUB BILLING

| # | Task | Reason | Files/resources | Risk | Validation | Expected result |
|---|---|---|---|---|---|---|
| B1 | Re-run do run `48662668327` **só após** o dono confirmar billing resolvido | Jobs nunca arrancaram (2 tentativas billing) | Actions run rc3 | Médio | Conclusão + jobs verdes, publish executado | Pré-release rc3 publicada |
| B2 | Download + verificação completa dos 4 assets rc3 | Sem assets não há release honesta | Assets da release rc3 | Médio | sha256sum -c, listagens, digests API | 4 assets íntegros verificados |
| B3 | Checks dos PRs Dependabot #4–#9 | CI dos PRs também depende de billing | PRs dependabot | Baixo | Checks por PR | Decisão de merge fora desta sessão |

## Tarefas — REQUIRES MANUAL VALIDATION

| # | Task | Reason | Files/resources | Risk | Validation | Expected result |
|---|---|---|---|---|---|---|
| M1 | Teste manual Linux (proprietário) | CI não substitui instalação real | `docs/RC_TESTING_LINUX.md` | — | Guia preenchido PASS/FAIL | Assinatura no guia |
| M2 | Teste manual Windows (professor) | Idem; sem credenciais do dono (repo público + rc3 publicado) | `docs/RC_TESTING_WINDOWS.md` | — | Guia preenchido PASS/FAIL | Assinatura no guia |
| M3 | Release estável `v1.0.0` | Proibida até M1+M2+CI+segurança+assets | tag v1.0.0 | Alto | Gates todos verdes | **Não executar nesta sessão** |

## Riscos e notas

- Email histórico em 328 commits/tags: exposição aceite e documentada; rewrite exigiria aprovação adicional explícita (não pedido aqui).
- Billing: não reexecutar às cegas; run já tem 2 tentativas falhadas por billing.
- JUnit 6.1.3 (PR #6) é major: rever isolado, nunca merge directo.
- CodeQL: code scanning continua não activado (anotação persistente) — recomendação ao dono, não bloqueia S1–S8.
- Nunca force-push, nunca apagar tags rc1/rc2/rc3, nunca publicar estável.
