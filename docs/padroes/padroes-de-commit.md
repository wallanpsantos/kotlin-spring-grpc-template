# Padrões de Commit

Convenção adotada neste repositório para padronizar mensagens de commit, baseada em
[iuricode/padroes-de-commits](https://github.com/iuricode/padroes-de-commits) e na especificação
[Conventional Commits](https://www.conventionalcommits.org/pt-br).

> **Governança de Git:** conforme [AGENTS.md](../../AGENTS.md), agentes de IA **não** executam `git commit` ou
> `git push` automaticamente sem solicitação explícita. Sempre que o usuário autorizar ou solicitar um commit (ou pedir
> uma sugestão de mensagem), este padrão deve ser seguido.

---

## 1. Formato da Mensagem

```text
:emoji: tipo(escopo opcional): descrição
```

- **`:emoji:`**: representa visualmente a mudança (shortcode como `:sparkles:` ou Unicode como `✨`).
- **`tipo`**: informa a intenção da alteração (ver seção 2).
- **`(escopo)`**: *opcional*; identifica o módulo ou área afetada neste repositório (ex.: `product`, `order`, `proto`,
  `arch`, `flyway`, `docs`, `build`).
- **`!`**: *opcional*; indica mudança que quebra compatibilidade (*breaking change*), ex.:
  `:sparkles: feat(proto)!: ...`.
- **`descrição`**: resumo curto e objetivo em **pt-BR**. Recomenda-se manter a primeira linha enxuta (idealmente até
  4 palavras após o prefixo) e usar o **corpo do commit** para detalhar impacto, motivação e instruções relevantes.

---

## 2. Tipos Suportados

| Tipo       | Finalidade                                                                                                |
|:-----------|:----------------------------------------------------------------------------------------------------------|
| `feat`     | Inclusão de um **novo recurso** ou funcionalidade (equivalente a `MINOR` no SemVer)                       |
| `fix`      | **Correção de erro** ou problema (equivalente a `PATCH` no SemVer)                                        |
| `docs`     | Mudanças apenas na **documentação** (README, `docs/`, comentários), sem alterar código de produção        |
| `test`     | Criação, alteração ou exclusão de **testes** (unitários, slice, arquitetura ou integração)                |
| `build`    | Alterações em arquivos de **build e dependências** (`build.gradle.kts`, `gradle/`, `settings.gradle.kts`) |
| `perf`     | Melhorias de **performance**                                                                              |
| `style`    | **Formatação de código** e lint (espaçamento, identação, estilo) sem alterar lógica                       |
| `refactor` | **Refatoração** que não altera comportamento externo nem corrige bugs                                     |
| `chore`    | Tarefas de manutenção, configuração de ambiente, pacotes ou `.gitignore`                                  |
| `ci`       | Mudanças em **integração contínua** (pipelines, `compose.yaml`, Docker)                                   |
| `raw`      | Alterações em arquivos de configuração brutos, dados, parâmetros ou *feature flags*                       |
| `cleanup`  | **Limpeza de código** (remoção de trechos comentados ou código desnecessário)                             |
| `remove`   | **Exclusão** de arquivos, diretórios ou funcionalidades obsoletas                                         |
| `init`     | **Commit inicial** do projeto                                                                             |
| `revert`   | **Reversão** de um commit anterior                                                                        |
| `security` | Correções ou melhorias de **segurança** (validação, autenticação, autorização, hardening)                 |

---

## 3. Tabela de Emojis e Palavras-chave

| Tipo de alteração                | Emoji | Shortcode            | Palavra-chave |
|:---------------------------------|:-----:|:---------------------|:--------------|
| Acessibilidade                   |  ♿   | `:wheelchair:`       | —             |
| Adicionando um teste             |  ✅   | `:white_check_mark:` | `test`        |
| Atualizando versão de submódulo  |  ⬆️   | `:arrow_up:`         | —             |
| Retrocedendo versão de submódulo |  ⬇️   | `:arrow_down:`       | —             |
| Adicionando uma dependência      |  ➕   | `:heavy_plus_sign:`  | `build`       |
| Alterações de revisão de código  |  👌   | `:ok_hand:`          | `style`       |
| Animações e transições           |  💫   | `:dizzy:`            | —             |
| Arquivo `.gitignore`             |  🙈   | `:see_no_evil:`      | `chore`       |
| Bugfix                           |  🐛   | `:bug:`              | `fix`         |
| Comentários                      |  💡   | `:bulb:`             | `docs`        |
| Commit inicial                   |  🎉   | `:tada:`             | `init`        |
| Configuração                     |  🔧   | `:wrench:`           | `chore`       |
| Dados                            |  🗃️   | `:card_file_box:`    | `raw`         |
| Deploy                           |  🚀   | `:rocket:`           | —             |
| Documentação                     |  📚   | `:books:`            | `docs`        |
| Em progresso                     |  🚧   | `:construction:`     | —             |
| Estilização de interface         |  💄   | `:lipstick:`         | `feat`        |
| Infraestrutura                   |  🧱   | `:bricks:`           | `ci`          |
| Limpeza de código                |  🧹   | `:broom:`            | `cleanup`     |
| Lista de ideias (*tasks*)        |  🔜   | `:soon:`             | —             |
| Mocks                            |  🤡   | `:clown_face:`       | `test`        |
| Mover / Renomear                 |  🚚   | `:truck:`            | `chore`       |
| Novo recurso                     |  ✨   | `:sparkles:`         | `feat`        |
| Gerenciamento de pacotes         |  📦   | `:package:`          | `build`       |
| Performance                      |  ⚡   | `:zap:`              | `perf`        |
| Refatoração                      |  ♻️   | `:recycle:`          | `refactor`    |
| Removendo um arquivo             |  🗑️   | `:wastebasket:`      | `remove`      |
| Removendo uma dependência        |  ➖   | `:heavy_minus_sign:` | `build`       |
| Responsividade                   |  📱   | `:iphone:`           | —             |
| Revertendo mudanças              |  💥   | `:boom:`             | `fix`         |
| Segurança                        |  🔒️   | `:lock:`             | `security`    |
| SEO                              |  🔍️   | `:mag:`              | —             |
| Tag de versão                    |  🔖   | `:bookmark:`         | —             |
| Teste de aprovação               |  ✔️   | `:heavy_check_mark:` | `test`        |
| Testes                           |  🧪   | `:test_tube:`        | `test`        |
| Texto                            |  📝   | `:pencil:`           | —             |
| Tipagem                          |  🏷️   | `:label:`            | —             |
| Tratamento de erros              |  🥅   | `:goal_net:`         | —             |

---

## 4. Complementos (Corpo e Rodapé)

Quando a primeira linha não for suficiente para explicar o contexto da alteração:

- **Corpo:** explique o **porquê** da mudança, impactos arquiteturais e eventuais cuidados operacionais.
- **Rodapé:** adicione referências a issues, ADRs ou revisores (ex.: `Refs #12`, `Reviewed-by: Nome`).

---

## 5. Exemplos no Contexto do `kotlin-spring-grpc-template`

```powershell
# Commit inicial
git commit -m ":tada: init: Commit inicial"

# Nova funcionalidade no módulo order
git commit -m ":sparkles: feat(order): reservar estoque via gRPC"

# Correção de bug no cliente gRPC
git commit -m ":bug: fix(grpc): aplicar deadline explícito"

# Documentação e padrões para IA
git commit -m ":books: docs: adicionar padrão de commits"

# Adição de testes de arquitetura ou integração
git commit -m ":white_check_mark: test(arch): validar isolamento do core"

# Refatoração sem alteração de comportamento
git commit -m ":recycle: refactor(product): extrair mapper de domínio"

# Alteração em build/dependências Gradle
git commit -m ":wrench: chore(build): configurar geração Protobuf"
```
