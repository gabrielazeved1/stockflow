#!/usr/bin/env bash
# roda o teste de carga e confere a integridade do banco depois
# uso: DATABASE_URL=... STOCKFLOW_REF_PASSWORD=... perf/run.sh [--verify-only]
# a api precisa estar no ar em BASE_URL (padrão http://localhost:8089) com a massa do perf/seed.sh
set -euo pipefail
# o sysctl do macOS fica em /usr/sbin, que nem todo shell tem no PATH
PATH="$PATH:/usr/sbin:/sbin"

fail() {
    echo "Erro: $*" >&2
    exit 1
}

[[ -n ${DATABASE_URL:-} ]] || fail "defina DATABASE_URL, por exemplo postgresql://usuario:senha@localhost:5545/stockflow"
[[ -n ${STOCKFLOW_REF_PASSWORD:-} ]] || fail "defina STOCKFLOW_REF_PASSWORD, a mesma senha usada no seed.sh"
command -v psql > /dev/null || fail "psql não encontrado no PATH"
verify_only=0
case ${1:-} in
    "") ;;
    --verify-only) verify_only=1 ;;
    *) fail "argumento desconhecido '$1', o único aceito é --verify-only" ;;
esac
(( verify_only == 1 )) || command -v k6 > /dev/null || fail "k6 não encontrado no PATH"

cd "$(dirname "$0")/.."
results=perf/results
mkdir -p "$results"

duration=${LOAD_DURATION:-3m}
# o token de acesso dura 15 minutos e a subida e o setup consomem parte dele
[[ $duration =~ ^([0-9]+)([sm])$ ]] || fail "LOAD_DURATION deve ser como 90s ou 3m, o valor recebido foi '$duration'"
seconds=${BASH_REMATCH[1]}
[[ ${BASH_REMATCH[2]} == m ]] && seconds=$(( seconds * 60 ))
(( seconds <= 720 )) || fail "LOAD_DURATION acima de 12 minutos, o token de acesso expiraria no meio da carga"

if (( verify_only == 0 )); then
    run_id="$(date +%Y%m%d%H%M%S)$(od -An -N2 -tx1 /dev/urandom | tr -d ' \n')"
    echo "$run_id" > "$results/run-id.txt"
    {
        echo "data: $(date -u +%Y-%m-%dT%H:%M:%SZ)"
        if [[ $(uname) == Darwin ]]; then
            echo "máquina: $(sysctl -n hw.model), $(sysctl -n hw.ncpu) núcleos, $(( $(sysctl -n hw.memsize) / 1073741824 )) GiB de memória"
        else
            echo "máquina: $(nproc) núcleos, $(awk '/MemTotal/ {printf "%d", $2 / 1048576}' /proc/meminfo) GiB de memória"
        fi
        echo "java: $(java -version 2>&1 | head -1)"
        echo "postgresql: $(psql "$DATABASE_URL" -Atc 'SHOW server_version')"
        echo "k6: $(k6 version)"
        echo "parâmetros: run_id=$run_id LOAD_DURATION=$duration BASE_URL=${BASE_URL:-http://localhost:8089} P95_QUERY_MS=${P95_QUERY_MS:-500} P95_WRITE_MS=${P95_WRITE_MS:-800} P95_DASHBOARD_MS=${P95_DASHBOARD_MS:-1000}"
    } > "$results/environment.txt"

    k6_exit=0
    RUN_ID=$run_id LOAD_DURATION=$duration k6 run perf/load-test.js || k6_exit=$?
else
    [[ -f $results/run-id.txt && -f $results/outbound_created.txt ]] || fail "não há rodada anterior em $results, rode o perf/run.sh sem argumento primeiro"
    run_id=$(< "$results/run-id.txt")
    k6_exit=0
fi

status=0
echo
echo "== conferência final (rodada $run_id) =="

if (( verify_only == 0 )); then
    if (( k6_exit == 0 )); then
        echo "metas de latência e erros 5xx: OK"
    else
        echo "metas de latência e erros 5xx: FALHOU (k6 saiu com código $k6_exit, veja a tabela acima)"
        status=1
    fi
fi

violations=$(psql "$DATABASE_URL" -At -F ' = ' -v ON_ERROR_STOP=1 -f perf/verify-invariants.sql)
if awk -F ' = ' '$2 != 0 { bad = 1 } END { exit !bad }' <<< "$violations"; then
    echo "integridade do banco: FALHOU"
    echo "$violations"
    status=1
else
    echo "integridade do banco: OK ($(wc -l <<< "$violations" | tr -d ' ') verificações, 0 violações)"
fi

if [[ ! -f $results/outbound_created.txt ]]; then
    echo "saídas concorrentes: FALHOU (o k6 não gravou $results/outbound_created.txt)"
    exit 1
fi
expected=$(tr -d '[:space:]' < "$results/outbound_created.txt")
actual=$(psql "$DATABASE_URL" -Atc "SELECT count(*) FROM stock_movements WHERE idempotency_key LIKE 'k6-out-$run_id-%'")
if [[ $expected == "$actual" ]]; then
    echo "saídas concorrentes: OK ($actual movimentações no banco, $expected respostas 201)"
else
    echo "saídas concorrentes: FALHOU ($actual movimentações no banco, $expected respostas 201)"
    status=1
fi

exit $status
