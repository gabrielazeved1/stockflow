#!/usr/bin/env bash
# roda o ponta a ponta contra um banco e uma api descartáveis
# uso: e2e/run.sh [--compose] [arquivo-ou-filtro do playwright...], por exemplo e2e/run.sh session
# com --compose, testa as imagens docker pelo nginx num projeto do compose descartável
set -euo pipefail

compose_mode=false
if [[ ${1:-} == --compose ]]; then
    compose_mode=true
    shift
fi

fail() {
    echo "Erro: $*" >&2
    exit 1
}

command -v docker > /dev/null || fail "docker não encontrado no PATH"
$compose_mode || command -v java > /dev/null || fail "java não encontrado no PATH"
command -v openssl > /dev/null || fail "openssl não encontrado no PATH"
docker info > /dev/null 2>&1 || fail "o docker não está respondendo, abra o Docker Desktop"

frontend_dir="$(cd "$(dirname "$0")/.." && pwd)"
root_dir="$(cd "$frontend_dir/.." && pwd)"
backend_dir="$root_dir/backend"

db_container=stockflow-e2e-db
db_port=5546
api_port=8090
web_port=4300
compose_project=stockflow-e2e

state_dir="$(mktemp -d)"
api_pid=""
web_pid=""

compose() {
    # --env-file /dev/null: nunca lê o .env de desenvolvimento, só o que este script exporta
    docker compose --project-directory "$root_dir" --project-name "$compose_project" --env-file /dev/null "$@"
}

cleanup() {
    # o volume removido é o do projeto descartável, nunca o do compose de desenvolvimento
    $compose_mode && compose down --volumes --remove-orphans > /dev/null 2>&1 || true
    [[ -n $web_pid ]] && kill "$web_pid" 2> /dev/null || true
    [[ -n $api_pid ]] && kill "$api_pid" 2> /dev/null || true
    docker stop "$db_container" > /dev/null 2>&1 || true
    rm -rf "$state_dir"
}
trap cleanup EXIT

wait_for() {
    local description=$1 url=$2 seconds=$3
    for _ in $(seq "$seconds"); do
        curl -fsS -o /dev/null "$url" 2> /dev/null && return 0
        sleep 1
    done
    echo "Erro: $description não respondeu em ${seconds}s ($url)" >&2
    return 1
}

for port in $db_port $api_port $web_port; do
    ! lsof -iTCP:"$port" -sTCP:LISTEN > /dev/null 2>&1 || fail "a porta $port já está em uso"
done

# segredos gerados a cada rodada, nunca gravados em arquivo versionado
export STOCKFLOW_JWT_SECRET="$(openssl rand -base64 48)"
export E2E_ADMIN_EMAIL=admin@e2e.local
export E2E_ADMIN_PASSWORD="$(openssl rand -hex 16)"

start_dev_stack() {
    echo "== banco descartável na porta $db_port =="
    docker run --rm -d --name "$db_container" --tmpfs /var/lib/postgresql \
        -e POSTGRES_DB=stockflow -e POSTGRES_USER=stockflow -e POSTGRES_PASSWORD=stockflow \
        -p "$db_port:5432" postgres:18-alpine > /dev/null
    for _ in $(seq 60); do
        docker exec "$db_container" pg_isready -U stockflow -d stockflow > /dev/null 2>&1 && break
        sleep 1
    done

    echo "== api na porta $api_port =="
    (cd "$backend_dir" && ./mvnw -q -DskipTests package)
    jar="$(ls "$backend_dir"/target/stockflow-api-*.jar | grep -v plain | head -1)"
    [[ -f $jar ]] || fail "jar da api não encontrado em $backend_dir/target"

    STOCKFLOW_ADMIN_EMAIL=$E2E_ADMIN_EMAIL STOCKFLOW_ADMIN_PASSWORD=$E2E_ADMIN_PASSWORD \
        java -Xmx384m -jar "$jar" \
        --spring.docker.compose.enabled=false \
        --server.port="$api_port" \
        --spring.datasource.url="jdbc:postgresql://localhost:$db_port/stockflow" \
        --spring.datasource.username=stockflow \
        --spring.datasource.password=stockflow \
        > "$state_dir/api.log" 2>&1 &
    api_pid=$!
    disown "$api_pid"
    wait_for "a api" "http://localhost:$api_port/actuator/health" 120 || { tail -40 "$state_dir/api.log"; exit 1; }

    echo "== aplicação web na porta $web_port =="
    cd "$frontend_dir"
    # o cli roda direto no node para que o pid guardado seja o do servidor e o kill o derrube
    node node_modules/@angular/cli/bin/ng.js serve --port "$web_port" --proxy-config e2e/proxy.e2e.json \
        > "$state_dir/web.log" 2>&1 &
    web_pid=$!
    disown "$web_pid"
    wait_for "o ng serve" "http://localhost:$web_port/" 120 || { tail -40 "$state_dir/web.log"; exit 1; }
}

start_compose_stack() {
    echo "== stack do compose (projeto $compose_project) na porta $web_port =="
    export STOCKFLOW_DB_PASSWORD="$(openssl rand -hex 16)"
    export STOCKFLOW_ADMIN_EMAIL=$E2E_ADMIN_EMAIL
    export STOCKFLOW_ADMIN_PASSWORD=$E2E_ADMIN_PASSWORD
    export STOCKFLOW_WEB_PORT=$web_port
    # as imagens são construídas uma por vez para caber na máquina de 8 GB
    compose build api
    compose build web
    compose up --detach --wait --wait-timeout 180 || { compose logs --tail 40; exit 1; }
}

check_compose_stack() {
    echo "== conferência da stack do compose =="
    local base="http://localhost:$web_port" headers
    headers="$(curl -fsSI "$base/")"
    for header in Content-Security-Policy X-Content-Type-Options Referrer-Policy "Cache-Control: no-cache"; do
        grep -qi "^$header" <<< "$headers" || fail "o index.html veio sem o cabeçalho $header"
    done
    local script
    script="$(curl -fsS "$base/" | grep -o 'main-[A-Za-z0-9_-]*\.js' | head -1)"
    curl -fsSI -H 'Accept-Encoding: gzip' "$base/$script" | grep -qi "immutable" || fail "$script veio sem cache longo"
    [[ "$(curl -fsS -o /dev/null -w '%{content_type}' "$base/produtos/1")" == text/html* ]] \
        || fail "a rota funda /produtos/1 não abriu a aplicação"
    for service in api web; do
        [[ "$(compose exec -T "$service" id -u)" != 0 ]] || fail "o serviço $service roda como root"
    done
    echo "cabeçalhos de segurança e cache, rota funda e usuários sem root: ok"
    docker image ls --format '{{.Repository}}:{{.Tag}} {{.Size}}' | grep -E '^stockflow-(api|web):latest '
}

if $compose_mode; then
    start_compose_stack
else
    start_dev_stack
fi

echo "== playwright =="
cd "$frontend_dir"
export E2E_BASE_URL="http://localhost:$web_port"
export E2E_STATE_FILE="$state_dir/state.json"
npx playwright test "$@"

if $compose_mode; then
    check_compose_stack
fi
