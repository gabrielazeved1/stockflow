#!/usr/bin/env bash
# cria dados de demonstração pela api pública da stack do compose, como alguém faria pelas telas
# uso: scripts/demo-data.sh, com a stack no ar (docker compose up) e o .env preenchido
set -euo pipefail

fail() {
    echo "Erro: $*" >&2
    exit 1
}

command -v curl > /dev/null || fail "curl não encontrado no PATH"

root_dir="$(cd "$(dirname "$0")/.." && pwd)"
env_file="$root_dir/.env"
[[ -f $env_file ]] || fail "não encontrei o .env em $root_dir, copie o .env.example e preencha"

# lê só as variáveis necessárias, sem executar o conteúdo do .env, e tira as aspas em volta como o compose
env_value() {
    local value
    value="$(sed -n "s/^$1=//p" "$env_file" | tail -1)"
    if [[ $value == \'*\' || $value == \"*\" ]]; then
        value=${value:1:${#value}-2}
    fi
    printf '%s' "$value"
}

admin_email="$(env_value STOCKFLOW_ADMIN_EMAIL)"
password="$(env_value STOCKFLOW_ADMIN_PASSWORD)"
web_port="$(env_value STOCKFLOW_WEB_PORT)"
[[ -n $admin_email && -n $password ]] || fail "STOCKFLOW_ADMIN_EMAIL e STOCKFLOW_ADMIN_PASSWORD precisam estar no .env"
# sempre o localhost: o script nunca escreve numa stack que não seja a desta máquina
api="http://localhost:${web_port:-8080}/api/v1"

json_escape() {
    local text=${1//\\/\\\\}
    printf '%s' "${text//\"/\\\"}"
}

new_uuid() {
    { uuidgen 2> /dev/null || cat /proc/sys/kernel/random/uuid; } | tr '[:upper:]' '[:lower:]'
}

# devolve o corpo da resposta e interrompe com a mensagem do servidor quando não é 2xx
call() {
    local method=$1 path=$2 body=${3:-} token=${4:-} idempotent=${5:-}
    local args=(-sS -X "$method" -H 'Content-Type: application/json' -w $'\n%{http_code}')
    [[ -n $token ]] && args+=(-H "Authorization: Bearer $token")
    [[ -n $idempotent ]] && args+=(-H "Idempotency-Key: $(new_uuid)")
    [[ -n $body ]] && args+=(--data "$body")
    local response status
    response="$(curl "${args[@]}" "$api$path")" || fail "a api não respondeu em $api, a stack está no ar?"
    status="${response##*$'\n'}"
    response="${response%$'\n'*}"
    [[ $status == 2* ]] || fail "$method $path respondeu $status: $response"
    printf '%s' "$response"
}

id_of() {
    grep -oE '"id":[0-9]+' | head -1 | cut -d: -f2
}

login() {
    call POST /auth/login "{\"email\":\"$1\",\"password\":\"$(json_escape "$password")\"}" \
        | sed -nE 's/.*"accessToken":"([^"]+)".*/\1/p'
}

admin="$(login "$admin_email")"
[[ -n $admin ]] || fail "não consegui entrar com o admin do .env"

call GET '/products?size=1' '' "$admin" | grep -q '"totalElements":0' \
    || fail "o banco já tem produtos, os dados de demonstração só entram num banco novo"

echo "== usuários"
call POST /users "{\"name\":\"Marina Costa\",\"email\":\"gerente@stockflow.local\",\"role\":\"MANAGER\",\"password\":\"$(json_escape "$password")\"}" "$admin" > /dev/null
call POST /users "{\"name\":\"Rafael Lima\",\"email\":\"operador@stockflow.local\",\"role\":\"OPERATOR\",\"password\":\"$(json_escape "$password")\"}" "$admin" > /dev/null
manager="$(login gerente@stockflow.local)"
operator="$(login operador@stockflow.local)"

echo "== categorias"
category() {
    local parent=${2:+,\"parentId\":$2}
    call POST /categories "{\"name\":\"$1\"$parent}" "$manager" | id_of
}
grocery="$(category Mercearia)"
grains="$(category Grãos "$grocery")"
drinks="$(category Bebidas "$grocery")"
produce="$(category Hortifruti)"
fruits="$(category Frutas "$produce")"
vegetables="$(category Legumes "$produce")"
cleaning="$(category Limpeza)"

echo "== fornecedores"
supplier() {
    call POST /suppliers "{\"legalName\":\"$1\",\"contactName\":\"$2\",\"cnpj\":\"$3\"}" "$manager" | id_of
}
food_supplier="$(supplier 'Distribuidora Paulista de Alimentos Ltda' 'Carlos Mendes' 11222333000181)"
produce_supplier="$(supplier 'Hortifruti Vale Verde Ltda' 'Juliana Prado' 44555666000181)"
cleaning_supplier="$(supplier 'Química Limpa Produtos de Limpeza Ltda' 'Pedro Alves' 77888999000181)"

echo "== produtos, compras e vendas"
# sku|nome|unidade|categoria|custo|venda|mínimo|fornecedor|compra|vendas separadas por espaço
products="
ARR-5KG|Arroz tipo 1 5 kg|UN|$grains|18.90|27.90|20|$food_supplier|80|6 4 9 3
FEI-1KG|Feijão carioca 1 kg|UN|$grains|6.20|9.49|30|$food_supplier|120|10 8 12
CAF-500|Café torrado e moído 500 g|PCT|$grains|14.30|21.90|15|$food_supplier|40|5 7 6 4 3
AGU-500|Água mineral sem gás 500 ml|UN|$drinks|0.85|2.50|48|$food_supplier|240|24 36 18
REF-2L|Refrigerante de cola 2 L|UN|$drinks|5.10|9.99|24|$food_supplier|60|12 9 15
TOM-KG|Tomate italiano|KG|$vegetables|4.80|8.99|10|$produce_supplier|25.5|6.35 4.2 7.125
BAN-KG|Banana prata|KG|$fruits|3.20|6.49|15|$produce_supplier|40|5.8 7.45 3.6
BAT-KG|Batata inglesa|KG|$vegetables|2.90|5.99|10|$produce_supplier|50|8.2 6.75
DET-500|Detergente neutro 500 ml|UN|$cleaning|1.70|3.29|24|$cleaning_supplier|72|12 10 8
SAB-5L|Sabão líquido 5 L|UN|$cleaning|22.50|38.90|6|$cleaning_supplier|8|2 1 1
"
# pares sku=id, porque o bash do macOS (3.2) não tem array associativo
product_ids=""
product_id() {
    local pair
    for pair in $product_ids; do
        [[ ${pair%%=*} == "$1" ]] && printf '%s' "${pair#*=}"
    done
}
while IFS='|' read -r sku name unit category_id cost sale minimum supplier_id bought sales; do
    [[ -n $sku ]] || continue
    id="$(call POST /products "{\"sku\":\"$sku\",\"name\":\"$name\",\"unit\":\"$unit\",\"categoryId\":$category_id,\"costPrice\":$cost,\"salePrice\":$sale,\"minQuantity\":$minimum}" "$manager" | id_of)"
    product_ids="$product_ids $sku=$id"
    call POST /stock-movements/inbound "{\"productId\":$id,\"quantity\":$bought,\"reason\":\"PURCHASE\",\"unitCost\":$cost,\"supplierId\":$supplier_id,\"notes\":\"Pedido de abertura da loja\"}" "$manager" idempotent > /dev/null
    for quantity in $sales; do
        call POST /stock-movements/outbound "{\"productId\":$id,\"quantity\":$quantity,\"reason\":\"SALE\"}" "$operator" idempotent > /dev/null
    done
done <<< "$products"

echo "== perda, avaria, devolução e ajuste"
call POST /stock-movements/outbound "{\"productId\":$(product_id BAN-KG),\"quantity\":2.3,\"reason\":\"LOSS\",\"notes\":\"Frutas passadas do ponto\"}" "$operator" idempotent > /dev/null
call POST /stock-movements/outbound "{\"productId\":$(product_id DET-500),\"quantity\":2,\"reason\":\"DAMAGE\",\"notes\":\"Embalagens furadas no transporte\"}" "$operator" idempotent > /dev/null
call POST /stock-movements/inbound "{\"productId\":$(product_id REF-2L),\"quantity\":1,\"reason\":\"CUSTOMER_RETURN\",\"notes\":\"Troca sem defeito\"}" "$operator" idempotent > /dev/null
call POST /stock-movements/adjustments "{\"productId\":$(product_id CAF-500),\"countedQuantity\":14,\"justification\":\"Contagem cíclica do corredor 2\"}" "$manager" idempotent > /dev/null

cat << DONE

Pronto: 3 usuários, 7 categorias, 3 fornecedores, 10 produtos e as movimentações de abertura.
Abra http://localhost:${web_port:-8080} e entre com qualquer um, todos com a senha do admin do .env:
  admin       $admin_email
  gerente     gerente@stockflow.local
  operador    operador@stockflow.local
DONE
