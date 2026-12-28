import { randomBytes, randomUUID } from 'node:crypto';
import { writeFileSync } from 'node:fs';
import { APIRequestContext, FullConfig, request } from '@playwright/test';
import { Credentials, E2eState, stateFile } from './support/state';

// cria pela api os usuários e os cadastros que os testes usam, num banco recém-criado pelo run.sh
export default async function globalSetup(config: FullConfig): Promise<void> {
  const baseURL = config.projects[0].use.baseURL;
  const admin: Credentials = {
    email: requiredEnv('E2E_ADMIN_EMAIL'),
    password: requiredEnv('E2E_ADMIN_PASSWORD'),
  };

  const anonymous = await request.newContext({ baseURL });
  const login = await anonymous.post('/api/v1/auth/login', { data: admin });
  await expectOk(login, 'login do ADMIN');
  const { accessToken } = (await login.json()) as { accessToken: string };
  await anonymous.dispose();

  const api = await request.newContext({
    baseURL,
    extraHTTPHeaders: { Authorization: `Bearer ${accessToken}` },
  });

  const manager = await createUser(api, 'Gerente E2E', 'gerente@e2e.local', 'MANAGER');
  const operator = await createUser(api, 'Operador E2E', 'operador@e2e.local', 'OPERATOR');

  const categoryId = await createId(api, '/api/v1/categories', { name: 'Mercearia' });
  const subcategoryId = await createId(api, '/api/v1/categories', {
    name: 'Bebidas',
    parentId: categoryId,
  });
  const supplierId = await createId(api, '/api/v1/suppliers', {
    legalName: 'Distribuidora E2E Ltda',
    cnpj: '11222333000181',
  });

  const unit = await createId(api, '/api/v1/products', {
    sku: 'E2E-UN-001',
    name: 'Água mineral 500 ml',
    unit: 'UN',
    minQuantity: 5,
    categoryId: subcategoryId,
    costPrice: 1.2,
    salePrice: 2.5,
  });
  await inbound(api, unit, 10);

  const bulk = await createId(api, '/api/v1/products', {
    sku: 'E2E-KG-001',
    name: 'Café em grãos',
    unit: 'KG',
    minQuantity: 5,
    categoryId,
    costPrice: 40,
    salePrice: 65.9,
  });
  await inbound(api, bulk, 2.5);

  const inactive = await createId(api, '/api/v1/products', {
    sku: 'E2E-UN-002',
    name: 'Produto descontinuado',
    unit: 'UN',
    categoryId,
  });
  await expectOk(
    await api.patch(`/api/v1/products/${inactive}/status`, { data: { active: false } }),
    'desativar produto',
  );

  await api.dispose();

  const state: E2eState = {
    admin,
    manager,
    operator,
    categoryId,
    subcategoryId,
    supplierId,
    products: { unit, bulk, inactive },
  };
  writeFileSync(stateFile(), JSON.stringify(state));
}

async function createUser(
  api: APIRequestContext,
  name: string,
  email: string,
  role: string,
): Promise<Credentials> {
  const password = randomBytes(12).toString('hex');
  await createId(api, '/api/v1/users', { name, email, role, password });
  return { email, password };
}

async function createId(api: APIRequestContext, url: string, data: object): Promise<number> {
  const response = await api.post(url, { data });
  await expectOk(response, `POST ${url}`);
  return ((await response.json()) as { id: number }).id;
}

async function inbound(api: APIRequestContext, productId: number, quantity: number): Promise<void> {
  const response = await api.post('/api/v1/stock-movements/inbound', {
    headers: { 'Idempotency-Key': randomUUID() },
    data: { productId, quantity, reason: 'CUSTOMER_RETURN' },
  });
  await expectOk(response, 'entrada inicial');
}

async function expectOk(
  response: Awaited<ReturnType<APIRequestContext['get']>>,
  step: string,
): Promise<void> {
  if (!response.ok()) {
    throw new Error(`${step} falhou com ${response.status()}: ${await response.text()}`);
  }
}

function requiredEnv(name: string): string {
  const value = process.env[name];
  if (!value) {
    throw new Error(`${name} não definido: rode os testes pelo e2e/run.sh`);
  }
  return value;
}
