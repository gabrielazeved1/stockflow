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
| `supplier` | Fornecedores |
| `inventory` | Saldo e movimentações de estoque |
| `audit` | Registro de alterações de cadastro |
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
    audit -.eventos.- catalog
    audit -.eventos.- supplier
    audit -.eventos.- identity
```

Quando um módulo precisa de algo de quem depende dele, a dependência é invertida. O cadastro de produto publica o evento síncrono `ProductCreated`, e o `inventory` cria o saldo zero na mesma transação. Para desativar um produto, o `catalog` consulta a interface `ProductDeactivationGuard`, que ele mesmo define e o `inventory` implementa. Assim o `catalog` nunca importa o `inventory`.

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

### Idempotência

Os endpoints de movimentação exigem o header `Idempotency-Key`. Um reenvio, como duplo clique ou nova tentativa de rede, devolve a movimentação original com `200` e o header `Idempotent-Replayed: true`, em vez de alterar o saldo de novo.

- Antes de qualquer regra de negócio, a transação pega um advisory lock do PostgreSQL derivado de (usuário, chave), com `pg_advisory_xact_lock`. Reenvios paralelos da mesma chave são serializados: o segundo espera e encontra a movimentação já gravada. Sem isso, o segundo poderia esbarrar numa regra (como saldo insuficiente) antes de ver a chave e responder `422` em vez de devolver o original.
- A movimentação guarda um hash do corpo da requisição. A mesma chave com outro conteúdo responde `409` (`/problems/idempotency-key-reused`).
- A restrição `UNIQUE (usuário, chave)` continua como última barreira.

## Segurança

- Access token JWT de 15 minutos, validado pelo OAuth2 Resource Server do Spring Security.
- Refresh token opaco e rotativo, guardado como hash no banco e enviado em cookie `HttpOnly`.
- Perfil e status do usuário são lidos do banco a cada requisição, então a desativação tem efeito imediato.
- Perfis `ADMIN`, `MANAGER` e `OPERATOR`, com autorização aplicada no backend.
- Senhas com BCrypt.

Estado atual: enquanto o JWT da Fase 3 não chega, a API usa HTTP Basic contra a tabela `users`, com as mesmas regras de perfil e usuário ativo. O primeiro `ADMIN` é criado a partir das variáveis `STOCKFLOW_ADMIN_EMAIL` e `STOCKFLOW_ADMIN_PASSWORD`.

## Persistência

| Tema | Decisão |
| ---- | ------- |
| Esquema | Flyway é a única fonte. Hibernate apenas valida (`ddl-auto=validate`). |
| Datas | `timestamptz` em UTC, `Instant` em Java |
| Quantidade e dinheiro | `BigDecimal`, `NUMERIC(14,3)` e `NUMERIC(19,4)`. Aceita produtos a granel. |
| Exclusão | Nenhuma exclusão física. Registros são desativados. |
| Cadastros | Lock otimista (`@Version`) contra edições simultâneas |
| Busca | `unaccent` + `pg_trgm` para busca por nome sem acento |

## Erros

Todas as respostas de erro seguem a **RFC 9457 (Problem Details)**, com um `type` estável por problema, por exemplo `/problems/insufficient-stock`. Assim o frontend reage ao tipo do erro, não ao texto da mensagem.

## Testes

- Integração com **PostgreSQL real via Testcontainers**, nunca banco em memória, porque a semântica de locks importa.
- Cenários de concorrência que disparam requisições simultâneas e verificam saldo final e histórico.
- Teste de arquitetura do Spring Modulith no CI.
