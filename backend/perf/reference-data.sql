-- gerador da massa de referência do PRD 5.1, sql puro para rodar por jdbc e por psql -f
-- só insere, sem desligar check, unique nem gatilho, então a massa já nasce com as invariantes do sistema
-- precisa da extensão pgcrypto, que o seed.sh cria antes
DROP SCHEMA IF EXISTS reference_data CASCADE;
CREATE SCHEMA reference_data;

-- cnpj de 12 dígitos-base mais os dois verificadores módulo 11
CREATE FUNCTION reference_data.cnpj(p_base bigint) RETURNS text
    LANGUAGE plpgsql IMMUTABLE AS $$
DECLARE
    v_digits text := lpad(p_base::text, 12, '0');
    v_sum int;
BEGIN
    SELECT sum(substr(v_digits, n, 1)::int * (ARRAY[5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2])[n])
    INTO v_sum FROM generate_series(1, 12) n;
    v_digits := v_digits || CASE WHEN v_sum % 11 < 2 THEN 0 ELSE 11 - v_sum % 11 END;
    SELECT sum(substr(v_digits, n, 1)::int * (ARRAY[6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2])[n])
    INTO v_sum FROM generate_series(1, 13) n;
    RETURN v_digits || CASE WHEN v_sum % 11 < 2 THEN 0 ELSE 11 - v_sum % 11 END;
END
$$;

CREATE FUNCTION reference_data.generate(
    p_products int, p_categories int, p_suppliers int, p_users int, p_movements int,
    p_seed double precision, p_password text, p_bcrypt_cost int) RETURNS text
    LANGUAGE plpgsql AS $$
DECLARE
    v_marker text := format('stockflow-reference-data v1 seed=%s products=%s categories=%s suppliers=%s movements=%s',
                            p_seed, p_products, p_categories, p_suppliers, p_movements);
    v_found_products bigint;
    v_found_categories bigint;
    v_found_suppliers bigint;
    v_found_movements bigint;
    v_roots int;
    v_admins int;
    v_managers int;
    v_user_ids bigint[];
    v_manager_ids bigint[];
    v_child_ids bigint[];
    v_supplier_ids bigint[];
    v_nonzero int;
    v_weight double precision;
    v_diff int;
    v_now timestamptz := now();
    v_start timestamptz := now() - interval '12 months';
    v_span interval := (now() - interval '1 minute') - (now() - interval '12 months');
    v_global bigint := 0;
    v_product record;
    v_whole boolean;
    v_inactive boolean;
    v_balance numeric;
    v_kind text;
    v_reason text;
    v_delta numeric;
    v_counted numeric;
    v_cost numeric;
    v_notes text;
    v_supplier bigint;
    v_user bigint;
    v_at timestamptz;
    v_random double precision;
    v_last_at timestamptz;
    a_type text[];
    a_reason text[];
    a_delta numeric[];
    a_before numeric[];
    a_after numeric[];
    a_counted numeric[];
    a_cost numeric[];
    a_notes text[];
    a_key text[];
    a_user bigint[];
    a_supplier bigint[];
    a_at timestamptz[];
BEGIN
    SELECT count(*) INTO v_found_products FROM products;
    SELECT count(*) INTO v_found_categories FROM categories;
    SELECT count(*) INTO v_found_suppliers FROM suppliers;
    SELECT count(*) INTO v_found_movements FROM stock_movements;

    IF v_found_products + v_found_categories + v_found_suppliers + v_found_movements > 0 THEN
        IF obj_description('products'::regclass, 'pg_class') = v_marker
           AND v_found_products = p_products AND v_found_categories = p_categories
           AND v_found_suppliers = p_suppliers AND v_found_movements = p_movements THEN
            RETURN 'A massa de referência já está presente, nada foi alterado.';
        END IF;
        RAISE EXCEPTION 'O banco difere da massa de referência (produtos %, categorias %, fornecedores %, movimentações %). '
            'Recrie o banco descartável e rode o script de novo.',
            v_found_products, v_found_categories, v_found_suppliers, v_found_movements;
    END IF;

    PERFORM setseed(p_seed);

    -- categorias: uma raiz a cada dez e as demais filhas, nove por raiz
    v_roots := greatest(1, p_categories / 10);
    INSERT INTO categories (name)
    SELECT 'Categoria ' || lpad(n::text, 3, '0') FROM generate_series(1, v_roots) n ORDER BY n;
    INSERT INTO categories (name, parent_id)
    SELECT 'Subcategoria ' || lpad(r.position::text, 3, '0') || '.' || c, r.id
    FROM (SELECT id, row_number() OVER (ORDER BY id) AS position FROM categories WHERE parent_id IS NULL) r
    CROSS JOIN generate_series(1, 9) c
    WHERE (r.position - 1) * 9 + c <= p_categories - v_roots
    ORDER BY r.position, c;
    SELECT array_agg(id ORDER BY id) INTO v_child_ids FROM categories WHERE parent_id IS NOT NULL;

    -- fornecedores: 95% ativos
    INSERT INTO suppliers (legal_name, cnpj, active)
    SELECT 'Fornecedor de Referência ' || lpad(n::text, 4, '0'), reference_data.cnpj(n * 10000 + 1), n % 20 <> 0
    FROM generate_series(1, p_suppliers) n ORDER BY n;
    SELECT array_agg(id ORDER BY id) INTO v_supplier_ids FROM suppliers WHERE active;

    -- usuários: 4% administradores e 16% gerentes, com ao menos um de cada
    v_admins := greatest(1, p_users * 4 / 100);
    v_managers := greatest(1, p_users * 16 / 100);
    INSERT INTO users (name, email, password_hash, role)
    SELECT 'Usuário de Referência ' || lower(u.role) || ' ' || u.position,
           'ref-' || lower(u.role) || '-' || CASE WHEN u.position < 100 THEN lpad(u.position::text, 2, '0')
                                                  ELSE u.position::text END || '@stockflow.test',
           '{bcrypt}' || crypt(p_password, gen_salt('bf', p_bcrypt_cost)),
           u.role
    FROM (SELECT 'ADMIN' AS role, n AS position, 1 AS sort FROM generate_series(1, v_admins) n
          UNION ALL SELECT 'MANAGER', n, 2 FROM generate_series(1, v_managers) n
          UNION ALL SELECT 'OPERATOR', n, 3 FROM generate_series(1, p_users - v_admins - v_managers) n) u
    ORDER BY u.sort, u.position;
    SELECT array_agg(id ORDER BY id) INTO v_user_ids FROM users WHERE email LIKE 'ref-%@stockflow.test';
    SELECT array_agg(id ORDER BY id) INTO v_manager_ids
    FROM users WHERE email LIKE 'ref-%@stockflow.test' AND role IN ('ADMIN', 'MANAGER');

    -- produtos: a cada 50 um inativo e a cada 20 um sem movimentação
    INSERT INTO products (sku, name, unit, min_quantity, active, cost_price, sale_price, category_id, created_at,
                          updated_at)
    SELECT 'REF-' || lpad(g.n::text, 6, '0'),
           'Produto de Referência ' || g.n,
           g.unit,
           CASE WHEN g.r_min_zero < 0.30 THEN 0
                WHEN g.unit IN ('UN', 'CX', 'PCT') THEN floor(5 + g.r_min * 96)
                ELSE round((5 + g.r_min * 95)::numeric, 3) END,
           g.n % 50 <> 7,
           CASE WHEN g.r_no_cost < 0.01 THEN NULL ELSE round((1 + g.r_cost * 499)::numeric, 2) END,
           round(((1 + g.r_cost * 499) * (1.2 + 0.8 * g.r_price))::numeric, 2),
           v_child_ids[1 + floor(g.r_category * cardinality(v_child_ids))::int],
           v_now - interval '13 months',
           v_now - interval '13 months'
    FROM (SELECT n,
                 CASE WHEN r_unit < 0.70 THEN 'UN' WHEN r_unit < 0.80 THEN 'CX' WHEN r_unit < 0.85 THEN 'PCT'
                      WHEN r_unit < 0.93 THEN 'KG' WHEN r_unit < 0.97 THEN 'L' ELSE 'M' END AS unit,
                 r_min_zero, r_min, r_no_cost, r_cost, r_price, r_category
          FROM (SELECT n, random() AS r_unit, random() AS r_min_zero, random() AS r_min, random() AS r_no_cost,
                       random() AS r_cost, random() AS r_price, random() AS r_category
                FROM generate_series(1, p_products) n) raw) g
    ORDER BY g.n;

    -- plano de movimentações por produto: ritmo decrescente com a posição e soma exata
    CREATE TEMP TABLE reference_plan (n int PRIMARY KEY, move_count int NOT NULL) ON COMMIT DROP;
    v_nonzero := p_products - p_products / 20;
    SELECT sum(1.0 / power(r, 0.55)) INTO v_weight FROM generate_series(1, v_nonzero) r;
    INSERT INTO reference_plan (n, move_count)
    SELECT n, CASE WHEN n % 20 = 0 THEN 0
                   ELSE greatest(CASE WHEN n % 50 = 7 THEN 2 ELSE 1 END,
                                 floor(p_movements * (1.0 / power(n - n / 20, 0.55)) / v_weight)::int) END
    FROM generate_series(1, p_products) n;
    SELECT p_movements - sum(move_count) INTO v_diff FROM reference_plan;
    IF v_diff >= 0 THEN
        UPDATE reference_plan
        SET move_count = move_count + v_diff / v_nonzero + CASE WHEN n - n / 20 <= v_diff % v_nonzero THEN 1 ELSE 0 END
        WHERE move_count > 0;
    ELSE
        UPDATE reference_plan SET move_count = move_count + v_diff WHERE n = 1;
    END IF;
    IF (SELECT min(move_count) FROM reference_plan WHERE n % 20 <> 0) < 1 THEN
        RAISE EXCEPTION 'A escala pedida não comporta uma movimentação por produto.';
    END IF;

    FOR v_product IN
        SELECT p.id, p.unit, p.active, p.cost_price, pl.move_count
        FROM products p JOIN reference_plan pl ON pl.n = substr(p.sku, 5)::int
        ORDER BY pl.n
    LOOP
        v_whole := v_product.unit IN ('UN', 'CX', 'PCT');
        v_inactive := NOT v_product.active;
        v_balance := 0;
        v_last_at := v_now - interval '13 months';
        a_type := '{}'; a_reason := '{}'; a_delta := '{}'; a_before := '{}'; a_after := '{}'; a_counted := '{}';
        a_cost := '{}'; a_notes := '{}'; a_key := '{}'; a_user := '{}'; a_supplier := '{}'; a_at := '{}';

        FOR i IN 1..v_product.move_count LOOP
            v_global := v_global + 1;
            v_at := v_start + v_span * ((i - 1 + random()) / v_product.move_count);
            v_counted := NULL; v_cost := NULL; v_notes := NULL; v_supplier := NULL;

            IF v_inactive AND i = v_product.move_count THEN
                v_kind := 'OUTBOUND';
            ELSIF i = 1 OR v_balance = 0 OR (v_inactive AND i = v_product.move_count - 1) THEN
                v_kind := 'INBOUND';
            ELSE
                v_random := random();
                v_kind := CASE WHEN v_random < 0.47 THEN 'INBOUND' WHEN v_random < 0.95 THEN 'OUTBOUND'
                               ELSE 'ADJUSTMENT' END;
            END IF;

            IF v_kind = 'ADJUSTMENT' THEN
                v_counted := greatest(0, v_balance + CASE WHEN v_whole THEN floor(random() * 21) - 10
                                                           ELSE round((random() * 20 - 10)::numeric, 3) END);
                IF v_counted = v_balance THEN
                    v_kind := 'INBOUND';
                    v_counted := NULL;
                END IF;
            END IF;

            IF v_kind = 'INBOUND' THEN
                v_delta := CASE WHEN v_whole THEN 1 + floor(random() * 50)
                                ELSE round((0.5 + random() * 49.5)::numeric, 3) END;
                IF random() < 0.80 THEN
                    v_reason := 'PURCHASE';
                    v_supplier := v_supplier_ids[1 + floor(random() * cardinality(v_supplier_ids))::int];
                    v_cost := round((coalesce(v_product.cost_price, 10) * (0.9 + 0.2 * random()))::numeric, 4);
                ELSE
                    v_reason := 'CUSTOMER_RETURN';
                END IF;
                v_user := v_user_ids[1 + (v_global % cardinality(v_user_ids))::int];
            ELSIF v_kind = 'OUTBOUND' THEN
                IF v_inactive AND i = v_product.move_count THEN
                    v_delta := -v_balance;
                    v_reason := 'SALE';
                ELSE
                    v_delta := -least(v_balance, CASE WHEN v_whole THEN 1 + floor(random() * 20)
                                                      ELSE round((0.5 + random() * 19.5)::numeric, 3) END);
                    v_random := random();
                    v_reason := CASE WHEN v_random < 0.04 THEN 'RETURN_TO_SUPPLIER' WHEN v_random < 0.80 THEN 'SALE'
                                     WHEN v_random < 0.88 THEN 'LOSS' WHEN v_random < 0.95 THEN 'DAMAGE'
                                     ELSE 'INTERNAL_USE' END;
                    IF v_reason = 'RETURN_TO_SUPPLIER' THEN
                        v_supplier := v_supplier_ids[1 + floor(random() * cardinality(v_supplier_ids))::int];
                    END IF;
                END IF;
                v_user := v_user_ids[1 + (v_global % cardinality(v_user_ids))::int];
            ELSE
                v_delta := v_counted - v_balance;
                v_reason := 'INVENTORY_COUNT';
                v_notes := 'Contagem de inventário da massa de referência';
                v_user := v_manager_ids[1 + (v_global % cardinality(v_manager_ids))::int];
            END IF;

            a_type := a_type || v_kind;
            a_reason := a_reason || v_reason;
            a_delta := a_delta || v_delta;
            a_before := a_before || v_balance;
            a_after := a_after || (v_balance + v_delta);
            a_counted := a_counted || v_counted;
            a_cost := a_cost || v_cost;
            a_notes := a_notes || v_notes;
            a_key := a_key || ('ref-' || v_global);
            a_user := a_user || v_user;
            a_supplier := a_supplier || v_supplier;
            a_at := a_at || v_at;
            v_balance := v_balance + v_delta;
            v_last_at := v_at;
        END LOOP;

        IF v_product.move_count > 0 THEN
            INSERT INTO stock_movements (product_id, type, reason, quantity_delta, balance_before, balance_after,
                                         counted_quantity, unit_cost, notes, idempotency_key, request_hash,
                                         created_by, supplier_id, occurred_at)
            SELECT v_product.id, t.c_type, t.c_reason, t.c_delta, t.c_before, t.c_after, t.c_counted, t.c_cost,
                   t.c_notes, t.c_key, encode(sha256(convert_to(t.c_key, 'UTF8')), 'hex'), t.c_user, t.c_supplier,
                   t.c_at
            FROM unnest(a_type, a_reason, a_delta, a_before, a_after, a_counted, a_cost, a_notes, a_key, a_user,
                        a_supplier, a_at)
                 AS t(c_type, c_reason, c_delta, c_before, c_after, c_counted, c_cost, c_notes, c_key, c_user,
                      c_supplier, c_at);
        END IF;
        INSERT INTO inventory_balances (product_id, quantity, updated_at) VALUES (v_product.id, v_balance, v_last_at);
    END LOOP;

    EXECUTE format('COMMENT ON TABLE products IS %L', v_marker);
    RETURN format('Massa gerada: %s produtos, %s categorias, %s fornecedores, %s usuários e %s movimentações.',
                  p_products, p_categories, p_suppliers, p_users, p_movements);
END
$$;
