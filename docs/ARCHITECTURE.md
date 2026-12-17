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

**Por que não microserviços?** Saldo e movimentação precisam mudar na mesma transação. Separá-los exigiria transações distribuídas para um sistema de uma única loja.

## Núcleo de estoque

### Saldo separado do histórico

- `inventory_balances` guarda o saldo atual (consulta O(1)).
- `stock_movements` é um livro-razão imutável: cada linha registra tipo, motivo, variação, saldo anterior, saldo posterior, responsável e data.
- Os dois são gravados **na mesma transação**. O saldo nunca muda sem uma movimentação correspondente.
- Uma trigger impede `UPDATE` e `DELETE` nas movimentações. Correções são novas movimentações.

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

### Idempotência

Os endpoints de movimentação exigem o header `Idempotency-Key`. A chave fica gravada na movimentação com restrição `UNIQUE (usuário, chave)`. Um reenvio, como duplo clique ou nova tentativa de rede, devolve a movimentação original em vez de alterar o saldo de novo, mesmo quando as requisições chegam em paralelo.

## Segurança

- Access token JWT de 15 minutos, validado pelo OAuth2 Resource Server do Spring Security.
- Refresh token opaco e rotativo, guardado como hash no banco e enviado em cookie `HttpOnly`.
- Perfil e status do usuário são lidos do banco a cada requisição, então a desativação tem efeito imediato.
- Perfis `ADMIN`, `MANAGER` e `OPERATOR`, com autorização aplicada no backend.
- Senhas com BCrypt.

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
