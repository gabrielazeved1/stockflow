#!/usr/bin/env bash
# gera a massa de referência (PRD 5.1) num banco local e descartável
# uso: DATABASE_URL=postgresql://usuario:senha@localhost:5545/stockflow STOCKFLOW_REF_PASSWORD=... perf/seed.sh
set -euo pipefail

fail() {
    echo "Erro: $*" >&2
    exit 1
}

host_of() {
    local authority=${1#*://}
    authority=${authority%%[/?#]*}
    authority=${authority##*@}
    if [[ $authority == \[* ]]; then
        authority=${authority#\[}
        echo "${authority%%]*}"
    else
        echo "${authority%%:*}"
    fi
}

[[ -n ${DATABASE_URL:-} ]] || fail "defina DATABASE_URL, por exemplo postgresql://usuario:senha@localhost:5545/stockflow"
[[ -n ${STOCKFLOW_REF_PASSWORD:-} ]] || fail "defina STOCKFLOW_REF_PASSWORD, a senha dos usuários de referência"
(( ${#STOCKFLOW_REF_PASSWORD} >= 10 )) || fail "STOCKFLOW_REF_PASSWORD precisa ter 10 caracteres ou mais"

# a massa é imutável depois de gerada, então só vale num banco descartável da própria máquina
[[ $DATABASE_URL == postgresql://* || $DATABASE_URL == postgres://* ]] || fail "DATABASE_URL deve começar com postgresql://"
host=$(host_of "$DATABASE_URL")
case $host in
    localhost | 127.0.0.1 | ::1) ;;
    *) fail "o script só roda contra banco local (localhost, 127.0.0.1 ou ::1), o host recebido foi '$host'" ;;
esac
# o libpq aceita host= na query e ele vale mais que o host da url
[[ $DATABASE_URL != *host=* && $DATABASE_URL != *hostaddr=* ]] || fail "a url não pode trazer host= nem hostaddr=, só banco local é aceito"

command -v psql > /dev/null || fail "psql não encontrado no PATH"

cd "$(dirname "$0")/.."
created_extension=0

cleanup() {
    psql "$DATABASE_URL" -q -c "DROP SCHEMA IF EXISTS reference_data CASCADE" > /dev/null 2>&1 || true
    if (( created_extension == 1 )); then
        psql "$DATABASE_URL" -q -c "DROP EXTENSION IF EXISTS pgcrypto" > /dev/null 2>&1 || true
    fi
}
trap cleanup EXIT

if [[ $(psql "$DATABASE_URL" -Atq -c "SELECT count(*) FROM pg_extension WHERE extname = 'pgcrypto'") == 0 ]]; then
    psql "$DATABASE_URL" -q -v ON_ERROR_STOP=1 -c "CREATE EXTENSION pgcrypto"
    created_extension=1
fi

# a senha entra por printenv dentro do psql, nunca na linha de comando nem em arquivo
psql "$DATABASE_URL" -q -v ON_ERROR_STOP=1 <<'SQL'
\set pw `printenv STOCKFLOW_REF_PASSWORD`
\i perf/reference-data.sql
SELECT reference_data.generate(20000, 200, 500, 50, 1000000, 0.42, :'pw', 10);
DROP SCHEMA reference_data CASCADE;
SQL

psql "$DATABASE_URL" -q -c "
    SELECT 'categorias' AS tabela, count(*) FROM categories
    UNION ALL SELECT 'fornecedores', count(*) FROM suppliers
    UNION ALL SELECT 'usuários', count(*) FROM users
    UNION ALL SELECT 'produtos', count(*) FROM products
    UNION ALL SELECT 'saldos', count(*) FROM inventory_balances
    UNION ALL SELECT 'movimentações', count(*) FROM stock_movements"
echo "Concluído em ${SECONDS}s."
