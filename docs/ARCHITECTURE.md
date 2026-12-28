# Arquitetura do StockFlow

## Visão geral

Aplicação web com frontend Angular consumindo uma API REST em Spring Boot, que persiste em PostgreSQL. O frontend nunca acessa o banco.

```mermaid
flowchart LR
    web[Angular SPA] -->|HTTPS + JWT| api[API Spring Boot]
    api -->|JDBC| db[(PostgreSQL)]
```

## Monólito modular

O backend é um único artefato organizado por domínio. As fronteiras entre módulos são verificadas por teste com **Spring Modulith**. Um módulo só usa a API pública de outro (pacote raiz). Subpacotes `internal` são privados, e o build falha se houver violação ou ciclo.

| Módulo | Responsabilidade |
| ------ | ---------------- |
| `identity` | Usuários, autenticação e perfis |
| `catalog` | Produtos e categorias |
| `supplier` | Fornecedores e validação de CNPJ |
| `inventory` | Saldo e movimentações de estoque |
| `audit` | Registro e consulta das alterações de cadastro |
| `dashboard` | Indicadores (somente leitura) |
| `shared` | Tratamento de erros e utilidades sem regra de negócio |

```mermaid
flowchart TD
    catalog --> identity
    supplier --> identity
    inventory --> catalog
    inventory --> supplier
    inventory --> identity
    dashboard --> inventory
    dashboard --> catalog
    audit --> identity
    audit -.eventos.- catalog
    audit -.eventos.- supplier
    audit -.eventos.- identity
```

Quando um módulo precisa de algo de quem depende dele, a dependência é invertida. O cadastro de produto publica o evento síncrono `ProductCreated`, e o `inventory` cria o saldo zero na mesma transação. Para desativar um produto, o `catalog` consulta a interface `ProductDeactivationGuard`, que ele mesmo define e o `inventory` implementa. Assim o `catalog` nunca importa o `inventory`.

O `inventory` consulta o fornecedor pela interface `SupplierCatalog` do módulo `supplier`, no mesmo desenho do `ProductCatalog`. O `audit` depende só de `shared` e de `identity.CurrentUser`: quem altera um cadastro publica um único `AuditEvent` genérico (`shared`) e o `audit` o grava, sem importar nenhum cadastro ([ADR-0011](adr/0011-evento-de-auditoria-generico.md)).

**Por que não microserviços?** Saldo e movimentação precisam mudar na mesma transação. Separá-los exigiria transações distribuídas para um sistema de uma única loja.

## Núcleo de estoque

### Saldo separado do histórico

- `inventory_balances` guarda o saldo atual (consulta O(1)).
- `stock_movements` é um livro-razão imutável: cada linha registra tipo, motivo, variação, saldo anterior, saldo posterior, responsável e data.
- Os dois são gravados **na mesma transação**. O saldo nunca muda sem uma movimentação correspondente.
- Uma trigger impede `UPDATE`, `DELETE` e `TRUNCATE` nas movimentações. Correções são novas movimentações.

### Concorrência

Duas saídas simultâneas de um produto com 1 unidade não podem ser aprovadas. A validação e a alteração acontecem numa única instrução atômica:

```sql
UPDATE inventory_balances
   SET quantity = quantity + :delta
 WHERE product_id = :productId
   AND quantity + :delta >= 0
RETURNING quantity;
```

- Nenhuma linha afetada significa saldo insuficiente, e a transação é desfeita.
- O lock de linha do PostgreSQL serializa operações concorrentes sem lógica de nova tentativa na aplicação.
- Ajustes por contagem física precisam ler o saldo para calcular a diferença e usam `SELECT ... FOR UPDATE`.
- `CHECK (quantity >= 0)` no banco é a última barreira contra bugs.

Descartados: validar em Java (perda de atualização), lock otimista em tudo (falhas frequentes sob disputa) e isolamento `SERIALIZABLE` (custo em todas as transações).

### Ordem dos locks

Toda transação trava primeiro o produto e depois o saldo, nunca o contrário, o que evita deadlock.

- Movimentações leem o produto com `FOR SHARE`: várias rodam em paralelo, e um produto inativo é recusado.
- A desativação trava o produto com `FOR UPDATE` e só então confere se o saldo é zero. Uma entrada simultânea espera a desativação terminar e vê o produto inativo, ou termina antes e faz a desativação ser recusada. Nunca sobra produto inativo com estoque (cenário CT-07).
- `occurred_at` usa `clock_timestamp()`, não `now()`, para que a ordem por data siga a ordem real de gravação sob disputa.

### Fornecedor na movimentação

Compra e devolução ao fornecedor exigem um fornecedor ativo, e os demais motivos o proíbem (RN18). A movimentação lê o fornecedor com `FOR SHARE`, depois do produto e antes do saldo, e a desativação do fornecedor trava com `FOR UPDATE`. Uma compra simultânea à desativação termina antes dela ou é recusada com `422`, e nunca sobra compra gravada depois de a desativação valer (CT-12). O fornecedor só entra no hash de idempotência quando informado, para que o reenvio de chaves antigas continue devolvendo a movimentação original.

### Idempotência

Os endpoints de movimentação exigem o header `Idempotency-Key`. Um reenvio, como duplo clique ou nova tentativa de rede, devolve a movimentação original com `200` e o header `Idempotent-Replayed: true`, em vez de alterar o saldo de novo.

- Antes de qualquer regra de negócio, a transação pega um advisory lock do PostgreSQL derivado de (usuário, chave), com `pg_advisory_xact_lock`. Reenvios paralelos da mesma chave são serializados: o segundo espera e encontra a movimentação já gravada. Sem isso, o segundo poderia esbarrar numa regra (como saldo insuficiente) antes de ver a chave e responder `422` em vez de devolver o original.
- A movimentação guarda um hash do corpo da requisição. A mesma chave com outro conteúdo responde `409` (`/problems/idempotency-key-reused`).
- A restrição `UNIQUE (usuário, chave)` continua como última barreira.

## Segurança

### Acesso e renovação

- **Access token** JWT HS256 de 15 minutos, validado pelo OAuth2 Resource Server do Spring Security, sem tolerância de relógio. Leva só `sub`, `iat`, `exp` e `jti`. O segredo vem de `STOCKFLOW_JWT_SECRET` e a API não sobe sem ele.
- **Refresh token** opaco de 256 bits, válido por 7 dias, enviado em cookie `HttpOnly`, `Secure`, `SameSite=Strict` e `Path=/api/v1/auth`. O banco guarda apenas o SHA-256.
- **Perfil e status** não vão no token. Cada requisição relê o usuário no banco, então desativação e troca de perfil valem na chamada seguinte.
- `Authorization` é ignorado em `/auth/login` e `/auth/refresh`, para um acesso expirado não impedir a renovação.

### Login sem vazamento

O login sempre compara a senha uma única vez, contra um hash fictício quando o e-mail não existe. E-mail inexistente, usuário inativo e senha errada devolvem a mesma resposta `401`, no mesmo tempo aproximado.

### Rotação e reutilização

```mermaid
sequenceDiagram
    participant C as Cliente
    participant A as API
    participant D as Banco
    C->>A: POST /auth/refresh (cookie)
    A->>D: UPDATE ... SET revoked_at WHERE hash AND ativo RETURNING user_id
    alt linha afetada
        A-->>C: 200, novo acesso e novo cookie
    else token já revogado e ainda válido
        A->>D: revoga todas as credenciais do usuário
        A-->>C: 401
    else desconhecido ou expirado
        A-->>C: 401
    end
```

Conferir e consumir a credencial é um único `UPDATE` condicional, então de duas renovações simultâneas só uma vence (CT-09). A revogação em massa fica fora do rollback do `401`.

### Revogação de sessões

Desativar o usuário, mudar o perfil e trocar a própria senha revogam todas as credenciais de renovação na mesma transação. Editar só nome ou e-mail não revoga.

### Último administrador

Toda operação que pode tirar um ADMIN ativo (desativar, rebaixar) toma antes um `pg_advisory_xact_lock` global, depois confere se existe outro ADMIN ativo. Sem o lock, dois ADMINs se desativando juntos passariam os dois pela checagem (CT-08). Ninguém desativa a si mesmo nem altera o próprio perfil.

### Autorização

- Perfis `ADMIN`, `MANAGER` e `OPERATOR`, aplicados no backend por regra de URL.
- A matriz do PRD §3.1 é testada por endpoint e por perfil. Um teste percorre os mapeamentos da API e falha quando um endpoint novo nasce sem linha na matriz.
- Senhas com BCrypt, de 10 caracteres a 72 bytes (limite do algoritmo).

## Cadastros e auditoria

### Categorias em dois níveis

A árvore tem no máximo dois níveis (RN19). Quem depende de uma categoria ativa a lê com `FOR SHARE` e relê o estado, e quem a desativa trava com `FOR UPDATE` e só então conta as dependências. A ordem de aquisição é sempre produto, categoria, e na árvore filha antes do pai, o que evita deadlock.

| Disputa | Resultado garantido |
| ------- | ------------------- |
| Desativar categoria × criar produto nela (CT-10) | Nunca produto ativo em categoria inativa |
| Desativar raiz × criar subcategoria (CT-11) | Nunca subcategoria ativa sob raiz inativa |
| Dar pai a uma raiz × criar subcategoria nela (CT-11) | Nunca três níveis |

Nome de categoria é único entre irmãs, sem diferenciar maiúsculas nem acentos, por índice único. Como `NULL` nunca é igual a `NULL`, o índice usa `COALESCE(parent_id, 0)` para as raízes também não se repetirem.

### Lock otimista

Os três `PUT` (categoria, produto e fornecedor) exigem `version`. A versão é comparada de forma explícita, e o `@Version` com `saveAndFlush` segura a corrida em que duas edições passam juntas pela comparação. Uma das duas recebe `409` (CT-14). Edição sem mudança devolve `200`, não avança a versão e não gera auditoria. A categoria toma `FOR UPDATE` antes de editar e por isso depende da comparação explícita, enquanto produto e fornecedor dependem do `@Version`.

### Auditoria

Toda criação, edição, ativação e desativação de produto, categoria, fornecedor e usuário gera um registro em `audit_logs`, na mesma transação da alteração. Se a gravação do registro falhar, a alteração é desfeita (FR-029). O registro guarda só os campos que mudaram, em `{"campo": {"from": ..., "to": ...}}`, e nunca senha, hash ou credencial: a troca de senha grava só `{"password": "changed"}`. A tabela é imutável por trigger (`UPDATE`, `DELETE` e `TRUNCATE`) e a consulta é restrita ao ADMIN, sem endpoint de escrita. Movimentações de estoque não entram no log, porque já são o próprio histórico.

## Painel e desempenho

### Instantâneo único

`GET /api/v1/dashboard` (ADMIN e MANAGER) executa uma consulta por indicador, todas dentro de **uma transação somente leitura em `REPEATABLE_READ`**. Assim o saldo, o estoque baixo, as últimas movimentações e o resumo do período enxergam o mesmo instante do banco, mesmo com escritas simultâneas (CT-15). Com `READ_COMMITTED` o teste reprovou em 208 de 1601 leituras, com leituras incoerentes entre saldo e movimentação, o que justifica o nível mais forte. O período é semiaberto (`from` inclusivo, `to` exclusivo), com padrão de 30 dias e máximo de 366. O resumo sempre devolve as 8 linhas de motivo, na ordem do enum, para o formato não mudar com o período.

### Documentação da API

Cada operação declara, com `@ApiProblems`, os problemas de erro que pode devolver e os perfis que a acessam. A configuração do OpenAPI completa o `401`, o `403` e o `500`, agrupa as respostas por status em `application/problem+json`, acrescenta os perfis à descrição e publica o catálogo de erros na descrição da API. Um teste percorre as operações da matriz de permissões e reprova qualquer uma sem resumo, perfis, descrição de parâmetros ou respostas de erro coerentes.

### Como a carga foi medida

O k6 roda 4 cenários em paralelo, somando 20 usuários virtuais: consultas (9), escritas (4), painel (3) e saídas concorrentes (4, sobre 5 produtos com 200 unidades). Toda chave de idempotência leva o identificador da rodada, para rodadas seguidas no mesmo banco não virarem reenvio. Ao final, o `perf/run.sh` confere 8 invariantes por SQL e compara as saídas `201` com as movimentações gravadas. A massa de referência é gerada em SQL puro, respeita todas as restrições do esquema e só roda em banco local. O resultado e o ambiente estão no README.

## Persistência

| Tema | Decisão |
| ---- | ------- |
| Esquema | Flyway é a única fonte. Hibernate apenas valida (`ddl-auto=validate`). |
| Datas | `timestamptz` em UTC, `Instant` em Java |
| Quantidade e dinheiro | `BigDecimal`, `NUMERIC(14,3)` e `NUMERIC(19,4)`. Aceita produtos a granel. |
| Exclusão | Nenhuma exclusão física. Registros são desativados. |
| Cadastros | Lock otimista (`@Version`) mais comparação explícita da versão contra edições simultâneas |
| Busca | `unaccent` + `pg_trgm` para busca por nome sem acento, em produtos e fornecedores |
| Migrações | `V6` auditoria, `V7` categorias, `V8` detalhes do produto, `V9` fornecedores, `V10` fornecedor na movimentação, `V11` índice de cobertura do período para o painel. A regra de fornecedor obrigatório nasce `NOT VALID`, porque as movimentações antigas são imutáveis e não têm fornecedor |

## Erros

Todas as respostas de erro seguem a **RFC 9457 (Problem Details)**, com um `type` estável por problema, por exemplo `/problems/insufficient-stock`. Assim o frontend reage ao tipo do erro, não ao texto da mensagem.

## Testes

- Integração com **PostgreSQL real via Testcontainers**, nunca banco em memória, porque a semântica de locks importa.
- Cenários de concorrência que disparam requisições simultâneas e verificam saldo final, histórico, sessões, o número de administradores ativos, a árvore de categorias, o CNPJ único e a edição com a mesma versão e a leitura coerente do painel durante escritas (CT-01 a CT-15).
- Prova inversa dos locks: cada trava foi removida temporariamente para confirmar que o teste de concorrência correspondente falha.
- Teste de arquitetura do Spring Modulith no CI.
