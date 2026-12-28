import http from 'k6/http';
import { check, fail, sleep } from 'k6';
import { Counter } from 'k6/metrics';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8089';
const PASSWORD = __ENV.STOCKFLOW_REF_PASSWORD;
const RUN_ID = __ENV.RUN_ID;
const DURATION = __ENV.LOAD_DURATION || '3m';
const TARGETS = {
  query: { p95: Number(__ENV.P95_QUERY_MS || 500), vus: 9 },
  write: { p95: Number(__ENV.P95_WRITE_MS || 800), vus: 4 },
  dashboard: { p95: Number(__ENV.P95_DASHBOARD_MS || 1000), vus: 3 },
  outbound: { p95: null, vus: 4 },
};
const HOT_PRODUCTS = 5;
const HOT_STOCK = 200;

const outboundCreated = new Counter('outbound_created');
const outboundInsufficient = new Counter('outbound_insufficient');
const serverErrors = new Counter('server_errors');

function scenario(group) {
  return {
    executor: 'ramping-vus',
    startVUs: 0,
    stages: [
      { duration: '30s', target: TARGETS[group].vus },
      { duration: DURATION, target: TARGETS[group].vus },
    ],
    gracefulRampDown: '10s',
    tags: { op_group: group },
    exec: group,
  };
}

const thresholds = { server_errors: ['count==0'] };
for (const group of Object.keys(TARGETS)) {
  const limit = TARGETS[group].p95;
  // os limites sem meta existem só para o k6 calcular a submétrica do grupo
  thresholds[`http_req_duration{op_group:${group}}`] = [limit === null ? 'max>=0' : `p(95)<${limit}`];
  thresholds[`http_req_failed{op_group:${group}}`] = ['rate>=0'];
  thresholds[`http_reqs{op_group:${group}}`] = ['count>=0'];
}

export const options = {
  scenarios: {
    query: scenario('query'),
    write: scenario('write'),
    dashboard: scenario('dashboard'),
    outbound: scenario('outbound'),
  },
  thresholds,
  summaryTrendStats: ['avg', 'med', 'p(95)', 'p(99)', 'max'],
};

function jsonHeaders(token, idempotencyKey) {
  const headers = { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` };
  if (idempotencyKey) {
    headers['Idempotency-Key'] = idempotencyKey;
  }
  return headers;
}

function login(email) {
  const response = http.post(`${BASE_URL}/api/v1/auth/login`, JSON.stringify({ email, password: PASSWORD }),
    { headers: { 'Content-Type': 'application/json' }, tags: { op_group: 'setup' } });
  if (response.status !== 200) {
    fail(`login de ${email} falhou com ${response.status}`);
  }
  return response.json('accessToken');
}

function getJson(path, token) {
  const response = http.get(`${BASE_URL}${path}`, { headers: jsonHeaders(token), tags: { op_group: 'setup' } });
  if (response.status !== 200) {
    fail(`GET ${path} falhou com ${response.status}`);
  }
  return response.json();
}

function leafCategories(categories) {
  return categories.flatMap((category) => [
    ...(category.parentId ? [category.id] : []),
    ...leafCategories(category.children || []),
  ]);
}

export function setup() {
  if (!PASSWORD || !RUN_ID) {
    fail('defina STOCKFLOW_REF_PASSWORD e RUN_ID (o perf/run.sh faz isso)');
  }
  const admin = login('ref-admin-01@stockflow.test');
  const manager = login('ref-manager-01@stockflow.test');
  const operator = login('ref-operator-01@stockflow.test');

  const categoryIds = leafCategories(getJson('/api/v1/categories?active=true&size=100', admin).content);
  const supplierIds = getJson('/api/v1/suppliers?active=true&size=100', admin).content.map((s) => s.id);
  // a ordem padrão da listagem é estável, então os produtos quentes são os mesmos em toda rodada
  const hotProducts = getJson('/api/v1/products?active=true&size=100', admin).content
    .filter((p) => p.sku.startsWith('REF-') && p.unit === 'UN')
    .slice(0, HOT_PRODUCTS)
    .map((p) => p.id);
  if (hotProducts.length < HOT_PRODUCTS || categoryIds.length === 0 || supplierIds.length === 0) {
    fail('a massa de referência não tem produtos, categorias ou fornecedores suficientes, rode o perf/seed.sh');
  }

  for (const id of hotProducts) {
    const balance = getJson(`/api/v1/inventory/${id}`, admin);
    if (Number(balance.quantity) === HOT_STOCK) {
      continue;
    }
    const response = http.post(`${BASE_URL}/api/v1/stock-movements/adjustments`,
      JSON.stringify({ productId: id, countedQuantity: HOT_STOCK, justification: 'Preparação do teste de carga' }),
      { headers: jsonHeaders(manager, `k6-setup-${RUN_ID}-${id}`), tags: { op_group: 'setup' } });
    if (response.status !== 201) {
      fail(`ajuste do produto ${id} falhou com ${response.status}: ${response.body}`);
    }
  }
  return { tokens: { admin, manager, operator }, categoryIds, supplierIds, hotProducts };
}

function pick(list) {
  return list[Math.floor(Math.random() * list.length)];
}

function noServerError(response) {
  if (response.status >= 500) {
    serverErrors.add(1);
  }
}

export function query(data) {
  const token = data.tokens.operator;
  const sku = `REF-${String(1 + Math.floor(Math.random() * 20000)).padStart(6, '0')}`;
  const paths = [
    `/api/v1/products?page=${Math.floor(Math.random() * 20)}&size=${pick([20, 50, 100])}`,
    `/api/v1/stock-movements?page=${Math.floor(Math.random() * 50)}&size=${pick([20, 100])}`,
    `/api/v1/products?q=Refer%C3%AAncia%20${1 + Math.floor(Math.random() * 20000)}`,
    `/api/v1/products?q=${sku}`,
    `/api/v1/inventory/${1 + Math.floor(Math.random() * 20000)}`,
  ];
  const response = http.get(`${BASE_URL}${pick(paths)}`, { headers: jsonHeaders(token) });
  noServerError(response);
  check(response, { 'consulta respondeu 200 ou 404': (r) => r.status === 200 || r.status === 404 });
  sleep(0.2);
}

export function write(data) {
  const token = data.tokens.manager;
  const sku = `K6-${__VU}-${__ITER}-${Math.floor(Math.random() * 1e6)}`;
  const created = http.post(`${BASE_URL}/api/v1/products`,
    JSON.stringify({
      sku, name: `Produto de carga ${sku}`, unit: 'UN', minQuantity: 5, categoryId: pick(data.categoryIds),
      costPrice: 10, salePrice: 15,
    }),
    { headers: jsonHeaders(token) });
  noServerError(created);
  if (!check(created, { 'produto criado': (r) => r.status === 201 })) {
    return;
  }
  const productId = created.json('id');
  const key = `k6-wr-${RUN_ID}-${__VU}-${__ITER}`;
  const returned = http.post(`${BASE_URL}/api/v1/stock-movements/inbound`,
    JSON.stringify({ productId, quantity: 3, reason: 'CUSTOMER_RETURN' }),
    { headers: jsonHeaders(token, `${key}-a`) });
  noServerError(returned);
  check(returned, { 'devolução registrada': (r) => r.status === 201 });
  const purchase = http.post(`${BASE_URL}/api/v1/stock-movements/inbound`,
    JSON.stringify({ productId, quantity: 7, reason: 'PURCHASE', unitCost: 10, supplierId: pick(data.supplierIds) }),
    { headers: jsonHeaders(token, `${key}-b`) });
  noServerError(purchase);
  check(purchase, { 'compra registrada': (r) => r.status === 201 });
  sleep(0.2);
}

export function dashboard(data) {
  const response = http.get(`${BASE_URL}/api/v1/dashboard`, { headers: jsonHeaders(data.tokens.admin) });
  noServerError(response);
  check(response, { 'painel respondeu 200': (r) => r.status === 200 });
  sleep(0.2);
}

export function outbound(data) {
  const response = http.post(`${BASE_URL}/api/v1/stock-movements/outbound`,
    JSON.stringify({ productId: pick(data.hotProducts), quantity: 1 + Math.floor(Math.random() * 5), reason: 'SALE' }),
    {
      headers: jsonHeaders(data.tokens.operator, `k6-out-${RUN_ID}-${__VU}-${__ITER}`),
      responseCallback: http.expectedStatuses(201, 422),
    });
  noServerError(response);
  if (response.status === 201) {
    outboundCreated.add(1);
  } else if (response.status === 422) {
    outboundInsufficient.add(1);
  }
  check(response, { 'saída respondeu 201 ou 422': (r) => r.status === 201 || r.status === 422 });
  sleep(0.2);
}

function metricValue(data, name, stat) {
  const metric = data.metrics[name];
  return metric && metric.values[stat] !== undefined ? metric.values[stat] : 0;
}

function counter(data, name) {
  return metricValue(data, name, 'count');
}

export function handleSummary(data) {
  const lines = ['', 'grupo      meta p95    p95 ms   p99 ms   média ms  erro %  req/s   veredito'];
  for (const group of Object.keys(TARGETS)) {
    const duration = `http_req_duration{op_group:${group}}`;
    const limit = TARGETS[group].p95;
    const p95 = metricValue(data, duration, 'p(95)');
    const verdict = limit === null ? 'só publicado' : (p95 < limit ? 'OK' : 'FALHOU');
    lines.push([
      group.padEnd(10),
      (limit === null ? '-' : `<${limit}`).padEnd(10),
      p95.toFixed(1).padStart(8),
      metricValue(data, duration, 'p(99)').toFixed(1).padStart(8),
      metricValue(data, duration, 'avg').toFixed(1).padStart(9),
      (metricValue(data, `http_req_failed{op_group:${group}}`, 'rate') * 100).toFixed(2).padStart(7),
      metricValue(data, `http_reqs{op_group:${group}}`, 'rate').toFixed(1).padStart(7),
      verdict,
    ].join(' '));
  }
  lines.push('',
    `saídas criadas (201): ${counter(data, 'outbound_created')}, recusadas por saldo (422): ${counter(data, 'outbound_insufficient')}`,
    `erros 5xx: ${counter(data, 'server_errors')} ${counter(data, 'server_errors') === 0 ? 'OK' : 'FALHOU'}`, '');
  return {
    'perf/results/summary.json': JSON.stringify(data, null, 2),
    'perf/results/outbound_created.txt': `${counter(data, 'outbound_created')}\n`,
    stdout: lines.join('\n'),
  };
}
