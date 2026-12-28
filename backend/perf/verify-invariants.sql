-- uma linha por verificação (nome, violacoes), o esperado é zero em todas
-- sql puro, sem comandos do psql, para rodar por jdbc e por psql -f
WITH movement_chain AS (
    SELECT m.balance_before,
           lag(m.balance_after) OVER (PARTITION BY m.product_id ORDER BY m.occurred_at, m.id) AS previous_after
    FROM stock_movements m
),
last_movement AS (
    SELECT DISTINCT ON (product_id) product_id, balance_after
    FROM stock_movements
    ORDER BY product_id, occurred_at DESC, id DESC
),
cnpj_sums AS (
    SELECT s.cnpj,
           (SELECT sum(substr(s.cnpj, n, 1)::int * (ARRAY[5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2])[n])
            FROM generate_series(1, 12) n) AS first_sum,
           (SELECT sum(substr(s.cnpj, n, 1)::int * (ARRAY[6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2])[n])
            FROM generate_series(1, 13) n) AS second_sum
    FROM suppliers s
    WHERE s.cnpj IS NOT NULL
)
SELECT 'saldo_negativo' AS nome, count(*) AS violacoes
FROM inventory_balances
WHERE quantity < 0
UNION ALL
SELECT 'saldo_diferente_do_ultimo_movimento', count(*)
FROM inventory_balances b
LEFT JOIN last_movement l ON l.product_id = b.product_id
WHERE b.quantity <> coalesce(l.balance_after, 0)
UNION ALL
SELECT 'cadeia_quebrada', count(*)
FROM movement_chain
WHERE balance_before <> coalesce(previous_after, 0)
UNION ALL
SELECT 'rn18_fornecedor', count(*)
FROM stock_movements
WHERE (reason IN ('PURCHASE', 'RETURN_TO_SUPPLIER')) <> (supplier_id IS NOT NULL)
UNION ALL
SELECT 'rn19_hierarquia',
       (SELECT count(*) FROM categories c JOIN categories parent ON parent.id = c.parent_id
        WHERE parent.parent_id IS NOT NULL)
       + (SELECT count(*) FROM products p JOIN categories c ON c.id = p.category_id
          WHERE p.active AND NOT c.active)
UNION ALL
SELECT 'rn17_inativo_com_saldo', count(*)
FROM products p
JOIN inventory_balances b ON b.product_id = p.id
WHERE NOT p.active AND b.quantity <> 0
UNION ALL
-- dígitos verificadores módulo 11, e cnpj de um dígito só repetido não vale
SELECT 'rn22_cnpj',
       (SELECT count(*) FROM cnpj_sums
        WHERE cnpj ~ '^(\d)\1{13}$'
           OR substr(cnpj, 13, 1)::int <> CASE WHEN first_sum % 11 < 2 THEN 0 ELSE 11 - first_sum % 11 END
           OR substr(cnpj, 14, 1)::int <> CASE WHEN second_sum % 11 < 2 THEN 0 ELSE 11 - second_sum % 11 END)
       + (SELECT count(cnpj) - count(DISTINCT cnpj) FROM suppliers)
UNION ALL
SELECT 'unicidade',
       (SELECT count(*) - count(DISTINCT sku) FROM products)
       + (SELECT count(*) - count(DISTINCT email) FROM users)
