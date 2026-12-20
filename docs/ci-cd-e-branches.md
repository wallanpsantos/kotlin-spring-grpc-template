# Governança de Branches, Stacked PRs e CI/CD

Este guia documenta o fluxo de trabalho Git, as proteções anti-contaminação entre **Staging** (`development`) e
**Produção** (`main`) e os pipelines automatizados configurados em `.github/workflows/`.

---

## 1. Modelo de Branches e Fluxos

```text
Fluxo de Produção (Trunk + Stacked PRs):
  main ──► feat/parte-1 ──► PR ──────────────────────────► main (CI completo, SEM deploy automático)
             └──► feat/parte-2 (stack) ──► PR (base parte-1 -> main) ─┘
                                                                       │
                                              Release/Tag (vX.Y.Z) ────┼─► CD Production
                                              Manual (main | tag) ─────┘

Fluxo de Staging (Branch efêmera sem exclusão):
  main ──► feat/parte-1 (ou temp/...) ──► PR ──► development ──► CD Staging automático
  main ══► [Reset Seg 06:00 BRT ou Manual + commit marcador] ══► development (+ redeploy Staging)
```

| Branch | Papel | Proteções no GitHub | Exclusão ao Mergear |
|:---|:---|:---|:---|
| **`main`** | Linha principal pronta para produção | Exclusão bloqueada, *force-push* bloqueado, exige PR e checks (`PR Lineage Guard`, `Build & Check (Java 25)`) | Nunca |
| **`development`** | Branch efêmera de integração contínua em **Staging** | Exclusão bloqueada, exige checks (`PR Lineage Guard`, `Build & Check (Java 25)`) em PRs | Nunca |
| **`feat/...` / `fix/...`** | Branches de trabalho **sempre criadas a partir da `main`** (ou de outra branch derivada da `main` em *stacks*) | — | Excluída no merge na `main`; **preservada** no merge em `development` |
| **`temp/...`** | Branches descartáveis exclusivas para testar/resolver conflitos em Staging (`development`) | Bloqueadas de abrir PR para `main` pelo `PR Lineage Guard` | **Excluída** automaticamente ao mergear em `development` |

---

## 2. Como Funciona a Proteção `development` ↛ `main` (*Marker Commit* + `Lineage Guard`)

Para permitir que uma mesma branch `feat/x` seja testada em Staging (`PR -> development`) e depois mergeada em `main`
(`PR -> main`), **sem** correr o risco de carregar código experimental de outros desenvolvedores presente em
`development`:

1. Toda vez que a branch `development` é recriada a partir da `main` (segunda-feira às 06:00 BRT ou manualmente), o
   workflow `.github/workflows/reset-development.yml` grava **1 commit vazio marcador**:
   ```text
   :wrench: chore(staging): resetar development a partir da main

   X-Staging-Ephemeral: true
   ```
2. Qualquer branch criada incorretamente a partir da `development` (mesmo logo após o reset de segunda-feira às 06:01) ou
   que tenha feito `git merge`/`git pull origin development` passa a carregar `X-Staging-Ephemeral: true` no histórico
   `origin/main..HEAD`.
3. O job **`PR Lineage Guard`** (`.github/workflows/ci.yml`) analisa o `head.sha` do PR e:
   - **Se o destino NÃO for `development` (`main` ou outra branch de stack):** bloqueia se `head_ref == development`, se
     `head_ref == temp/*` (contra `main`), se contiver `origin/development` como ancestral ou se houver qualquer commit
     com `X-Staging-Ephemeral: true` em `origin/main..HEAD`.
   - **Se o destino FOR `development`:** bloqueia branches sem prefixo `temp/` que contenham `X-Staging-Ephemeral: true`
     (evitando que o desenvolvedor contamine sua branch de feature ao clicar em *"Resolve conflicts"* puxando
     `development`). Para `temp/*`, rejeita marcadores antigos de uma `development` já descartada em semanas anteriores.

> **Importante sobre conflitos apenas em Staging:** se sua branch `feat/x` der conflito ao abrir PR para `development`,
> **nunca** faça merge da `development` dentro de `feat/x`. Crie uma branch temporária `temp/x-staging` a partir de
> `feat/x`, resolva o conflito com `development` nela e abra o PR `temp/x-staging -> development` (que será excluída
> automaticamente após o merge).

---

## 3. Fluxo de *Stacked PRs* (PRs Empilhados)

Quando uma entrega é dividida em PRs menores e dependentes (`main -> feat/p1 -> feat/p2`):

1. Crie `feat/p1` a partir da `main` e abra o PR `feat/p1 -> main`.
2. Crie `feat/p2` a partir de `feat/p1` e abra o PR `feat/p2 -> feat/p1`.
   - O `PR Lineage Guard` aceita `feat/p2 -> feat/p1` porque nenhuma delas herda histórico de `development`.
3. Ao mergear `feat/p1 -> main`, o workflow `.github/workflows/pr-branch-cleanup.yml`:
   - Redireciona automaticamente a base do PR aberto de `feat/p2` de `feat/p1` para `main`;
   - Exclui a branch `feat/p1`.
4. No terminal local, atualize a pilha de forma automática habilitando uma única vez no Git:
   ```powershell
   git config --global rebase.updateRefs true
   ```
   Em seguida, rode `git fetch origin` e `git rebase origin/main` na ponta da stack (`feat/p2`).

---

## 4. Pipelines Disponíveis (`.github/workflows/`)

| Workflow | Gatilho | Comportamento |
|:---|:---|:---|
| **`ci.yml`** | `pull_request` (`opened`, `synchronize`, `reopened`, `edited`) e `push` em `main` | Executa `PR Lineage Guard` (em PRs) e `./gradlew check bootJar` (Java 25 + Testcontainers). **Push na `main` apenas valida o build, sem deploy.** |
| **`staging-cd.yml`** | `push` em `development` (após merge) ou `workflow_call` do reset | Executa `./gradlew check`, constrói a imagem Docker multi-stage (`Dockerfile`), publica no GHCR (`ghcr.io/<owner>/<repo>:staging`) e executa o deploy no Environment **`staging`**. |
| **`reset-development.yml`** | `schedule` (`0 9 * * 1` = **Seg 06:00 BRT**) ou `workflow_dispatch` | Atualiza `refs/heads/development` a partir de `origin/main` com o marcador `X-Staging-Ephemeral: true` (**sem deletar a branch**) e aciona automaticamente `staging-cd.yml`. |
| **`deploy-production.yml`** | `release: [published]` ou `workflow_dispatch` | Valida que a origem (`main` ou tag `v*`) pertence ao histórico da `main`, resolve os módulos afetados via `.github/deploy-modules.json`, valida `./gradlew check`, publica imagem no GHCR e implanta no Environment **`production`**. |
| **`pr-branch-cleanup.yml`** | `pull_request: [closed]` (quando `merged == true`) | Na `main`/stack: redireciona PRs empilhados abertos e exclui a branch. Na `development`: mantém a branch, exceto se começar com `temp/` (então exclui). |

---

## 5. Deploy em Produção (`deploy-production.yml`) e Mapa de Módulos

### Modos de disparo em Produção

1. **Automático via Release no GitHub (`release: published`):** implanta todos os módulos a partir da tag da release
   (ex.: `v1.0.0`), validando antes que a tag aponta para um commit da `main`.
2. **Manual (`Actions → CD - Deploy Production → Run workflow`):**
   - `source_ref`: informe uma tag (ex.: `v1.0.0`) **ou** `main`.
   - `deploy_scope`:
     - **`changed`** *(padrão)*: compara `source_ref` com a tag rastreadora `prod-deployed` (ou última tag `v*` anterior).
       - Alterações apenas em `ignoredPaths` (`docs/`, `*.md`, `tasks/`): **não** faz deploy.
       - Alterações apenas em pacotes de um módulo específico (ex.: `order/`): implanta **apenas** esse módulo.
       - Alterações em `sharedPaths` (`build.gradle.kts`, `proto/`, `shared/`, `config/`, `Dockerfile`, `resources/`) ou
         em qualquer arquivo fora dos módulos mapeados: implanta **todos os módulos**.
     - **`module`**: implanta apenas o módulo informado em `target_module` (ex.: `product` ou `order`), sem mover a tag
       global `prod-deployed`.
     - **`all`**: força deploy completo de todos os módulos e atualiza `prod-deployed`.

### Adaptação para serviços derivados (`Dia 0`)

- Atualize `.github/deploy-modules.json` substituindo os módulos de exemplo `product` e `order` pelos Bounded Contexts
  reais do novo serviço (ou por uma entrada única caso não queira matriz por módulo).
- Nos passos marcados como *"Gancho de deploy"* em `staging-cd.yml` e `deploy-production.yml`, substitua o resumo pelo
  comando real de rollout do ambiente (`kubectl`, `helm`, Cloud Run, ECS, etc.) usando os secrets configurados nos
  GitHub Environments `staging` e `production`.

---

## 6. Reset da `development` por Qualquer Membro da Organização (Rulesets + Permissão)

Quando o Ruleset da branch `development` estiver configurado com bloqueio de *force-push* para usuários humanos, qualquer
membro da organização com acesso de execução ao workflow consegue clicar em **Run workflow** em
`Reset Development (Staging)`. Para que o push de reset funcione mesmo com *force-push* bloqueado para devs no Ruleset:

1. Em ambiente de **organização no GitHub**, crie uma **GitHub App** com permissão `Repository → Contents: Read and write`.
2. Instale a App nos repositórios e adicione-a na **Bypass list** do Ruleset `protect-development`.
3. Configure no repositório ou organização:
   - **Variable:** `DEV_RESET_APP_ID` (ID da GitHub App)
   - **Secret:** `DEV_RESET_APP_PRIVATE_KEY` (chave privada PEM da App)
   *(Alternativamente, em repositório pessoal ou sem App, pode-se usar o secret `DEV_RESET_TOKEN` com um Fine-Grained PAT de
   admin na Bypass list; se nenhum estiver definido, o workflow faz fallback para `github.token`.)*
