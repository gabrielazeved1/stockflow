import { randomUUID } from 'node:crypto';
import { APIRequestContext, expect, Locator, Page, test } from '@playwright/test';
import { apiToken, signIn } from './support/session';
import { Credentials, readState } from './support/state';

const state = readState();

interface ApiMovement {
  quantityDelta: number;
  notes: string | null;
}

function rowOf(page: Page, sku: string): Locator {
  return page.getByRole('row').filter({ hasText: sku });
}

// saldo como aparece na tela, em formato brasileiro
async function balanceShown(page: Page, sku: string): Promise<string> {
  return (await rowOf(page, sku).getByRole('cell').nth(3).textContent())?.trim() ?? '';
}

async function chooseReason(page: Page, reason: string): Promise<void> {
  await page.getByRole('combobox', { name: 'Motivo' }).click();
  await page.getByRole('option', { name: reason, exact: true }).click();
}

async function pickFromAutocomplete(page: Page, label: string, text: string, option: string): Promise<void> {
  await page.getByLabel(label, { exact: true }).fill(text);
  await page.getByRole('option', { name: option }).click();
}

async function movementsWithNotes(
  request: APIRequestContext,
  credentials: Credentials,
  productId: number,
  notes: string,
): Promise<ApiMovement[]> {
  const token = await apiToken(request, credentials);
  const response = await request.get(`/api/v1/stock-movements?productId=${productId}&size=100`, {
    headers: { Authorization: `Bearer ${token}` },
  });
  expect(response.ok()).toBe(true);
  const page = (await response.json()) as { content: ApiMovement[] };
  return page.content.filter((movement) => movement.notes === notes);
}

test('o operador registra uma saída pela linha do produto e volta ao estoque com o saldo novo', async ({ page }) => {
  await signIn(page, state.operator);
  await page.getByLabel('Buscar por nome ou SKU').fill('E2E-UN-001');
  await page.getByLabel('Buscar por nome ou SKU').press('Enter');
  await expect(page).toHaveURL(/q=E2E-UN-001/);
  const before = Number(await balanceShown(page, 'E2E-UN-001'));

  await rowOf(page, 'E2E-UN-001').getByRole('link', { name: 'Saída' }).click();
  await expect(page.getByLabel('Produto')).toHaveValue('E2E-UN-001 · Água mineral 500 ml');
  await chooseReason(page, 'Venda');
  await page.getByLabel('Quantidade', { exact: true }).fill('1');
  await page.getByRole('button', { name: 'Registrar' }).click();

  await expect(page).toHaveURL(/\/estoque\?q=E2E-UN-001$/);
  await expect(rowOf(page, 'E2E-UN-001').getByRole('cell').nth(3)).toHaveText(String(before - 1));
});

test('o gerente registra uma compra com fornecedor e custo pela tela de movimentações', async ({ page }) => {
  await signIn(page, state.manager);
  await page.getByRole('link', { name: 'Movimentações' }).click();
  await page.getByRole('link', { name: 'Nova entrada' }).click();
  // o histórico também tem um campo de produto: só digita depois que o formulário abriu
  await expect(page.getByRole('heading', { name: 'Nova entrada' })).toBeVisible();

  await pickFromAutocomplete(page, 'Produto', 'Café', 'E2E-KG-001 · Café em grãos');
  await chooseReason(page, 'Compra');
  await page.getByLabel('Quantidade', { exact: true }).fill('1,5');
  await pickFromAutocomplete(page, 'Fornecedor', 'Distribuidora', 'Distribuidora E2E Ltda');
  await page.getByLabel('Custo unitário').fill('40,50');
  await page.getByRole('button', { name: 'Registrar' }).click();

  const confirmation = page.getByRole('status');
  await expect(confirmation).toContainText('Movimentação registrada');
  await expect(confirmation).toContainText('E2E-KG-001 · Café em grãos');
  await confirmation.getByRole('link', { name: 'Ver detalhe' }).click();
  await expect(page.getByText('Distribuidora E2E Ltda')).toBeVisible();
  await expect(page.getByText('R$\u00a040,50')).toBeVisible();
});

test('o gerente ajusta pela contagem vendo a diferença antes de confirmar', async ({ page }) => {
  await signIn(page, state.manager);
  await page.getByRole('link', { name: 'Estoque' }).click();
  await page.getByLabel('Buscar por nome ou SKU').fill('E2E-UN-001');
  await page.getByLabel('Buscar por nome ou SKU').press('Enter');
  const before = Number(await balanceShown(page, 'E2E-UN-001'));

  await rowOf(page, 'E2E-UN-001').getByRole('link', { name: 'Ajuste' }).click();
  await expect(page.getByText(`Saldo atual: ${before} UN`)).toBeVisible();
  await page.getByLabel('Quantidade contada').fill(String(before + 2));
  await expect(page.getByText('Diferença: +2')).toBeVisible();
  await page.getByLabel('Justificativa').fill('Contagem do fim do mês no e2e');
  await page.getByRole('button', { name: 'Registrar' }).click();

  await expect(page).toHaveURL(/\/estoque\?q=E2E-UN-001$/);
  await expect(rowOf(page, 'E2E-UN-001').getByRole('cell').nth(3)).toHaveText(String(before + 2));
});

test('produto em quilo aceita 0,125', async ({ page, request }) => {
  const notes = `e2e-kg-${randomUUID()}`;
  await signIn(page, state.operator);

  await page.goto(`/movimentacoes/nova?tipo=entrada&produto=${state.products.bulk}`);
  await expect(page.getByLabel('Produto')).toHaveValue('E2E-KG-001 · Café em grãos');
  await chooseReason(page, 'Devolução de cliente');
  await page.getByLabel('Quantidade', { exact: true }).fill('0,125');
  await page.getByLabel('Observação (opcional)').fill(notes);
  await page.getByRole('button', { name: 'Registrar' }).click();

  await expect(page.getByRole('status')).toContainText('Movimentação registrada');
  const recorded = await movementsWithNotes(request, state.operator, state.products.bulk, notes);
  expect(recorded.map((movement) => movement.quantityDelta)).toEqual([0.125]);
});

test('rede cortada depois de o servidor gravar: o reenvio pelo botão não duplica', async ({ page, request }) => {
  const notes = `e2e-rede-${randomUUID()}`;
  await signIn(page, state.operator);
  await page.goto(`/movimentacoes/nova?tipo=entrada&produto=${state.products.unit}`);
  await expect(page.getByLabel('Produto')).toHaveValue(/E2E-UN-001/);
  await chooseReason(page, 'Devolução de cliente');
  await page.getByLabel('Quantidade', { exact: true }).fill('3');
  await page.getByLabel('Observação (opcional)').fill(notes);

  // a requisição chega ao servidor, que grava, e só a resposta se perde no caminho
  await page.route('**/api/v1/stock-movements/inbound', async (route) => {
    await route.fetch();
    await route.abort('connectionreset');
  });
  await page.getByRole('button', { name: 'Registrar' }).click();
  await expect(page.getByRole('alert')).toContainText('Não foi possível confirmar o registro. Tente de novo.');

  await page.unroute('**/api/v1/stock-movements/inbound');
  await page.getByRole('button', { name: 'Registrar' }).click();

  await expect(page.getByRole('status')).toContainText('Movimentação registrada');
  expect(await movementsWithNotes(request, state.operator, state.products.unit, notes)).toHaveLength(1);
});

test('duas vendas iguais seguidas são duas movimentações', async ({ page, request }) => {
  const notes = `e2e-duas-${randomUUID()}`;
  await signIn(page, state.operator);
  await page.goto(`/movimentacoes/nova?tipo=saida&produto=${state.products.unit}`);
  await expect(page.getByLabel('Produto')).toHaveValue(/E2E-UN-001/);
  await chooseReason(page, 'Venda');

  for (let sale = 0; sale < 2; sale++) {
    await page.getByLabel('Quantidade', { exact: true }).fill('1');
    await page.getByLabel('Observação (opcional)').fill(notes);
    await page.getByRole('button', { name: 'Registrar' }).click();
    await expect(page.getByRole('status')).toContainText('Movimentação registrada');
    await expect(page.getByLabel('Quantidade', { exact: true })).toHaveValue('');
  }

  expect(await movementsWithNotes(request, state.operator, state.products.unit, notes)).toHaveLength(2);
});

test('saída maior que o saldo mostra a mensagem do servidor e mantém o formulário', async ({ page }) => {
  await signIn(page, state.operator);
  await page.goto(`/movimentacoes/nova?tipo=saida&produto=${state.products.unit}`);
  await expect(page.getByLabel('Produto')).toHaveValue(/E2E-UN-001/);
  await chooseReason(page, 'Venda');
  await page.getByLabel('Quantidade', { exact: true }).fill('100000');

  await page.getByRole('button', { name: 'Registrar' }).click();

  await expect(page.getByRole('alert')).toContainText('insuficiente');
  await expect(page.getByLabel('Quantidade', { exact: true })).toHaveValue('100000');
});

test('produto inativo não tem ações no estoque', async ({ page }) => {
  await signIn(page, state.admin);
  await page.getByRole('link', { name: 'Estoque' }).click();
  await page.getByLabel('Buscar por nome ou SKU').fill('E2E-UN-002');
  await page.getByLabel('Buscar por nome ou SKU').press('Enter');

  const row = rowOf(page, 'E2E-UN-002');
  await expect(row).toContainText('Inativo');
  await expect(row.getByRole('link')).toHaveCount(0);
});
