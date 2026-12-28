import { randomBytes, randomUUID } from 'node:crypto';
import { expect, Page, test } from '@playwright/test';
import { apiToken, signIn } from './support/session';
import { Credentials, readState } from './support/state';

const state = readState();

async function choose(page: Page, label: string, option: string): Promise<void> {
  await page.getByRole('combobox', { name: label }).click();
  await page.getByRole('option', { name: option, exact: true }).click();
}

function newCredentials(): Credentials {
  return { email: `e2e-${randomUUID().slice(0, 8)}@e2e.local`, password: randomBytes(12).toString('hex') };
}

test('o gerente cai no painel, vê o valor estimado e abre o estoque baixo pelo atalho', async ({ page }) => {
  await signIn(page, state.manager);

  await expect(page).toHaveURL(/\/dashboard$/);
  const value = page.locator('section').filter({ has: page.getByRole('heading', { name: 'Valor do estoque' }) });
  await expect(value).toContainText('R$');
  await expect(value).toContainText('valor estimado (custo de cadastro)');
  await expect(page.locator('section').filter({ hasText: 'Estoque baixo' })).toContainText('E2E-KG-001');

  await page.getByRole('link', { name: 'Ver todos' }).click();

  await expect(page).toHaveURL(/\/estoque\?baixo=1$/);
  await expect(page.getByRole('switch', { name: 'Só estoque baixo' })).toBeChecked();
  await expect(page.getByRole('row').filter({ hasText: 'E2E-KG-001' })).toBeVisible();
});

test('um período sem movimentações mostra zeros no painel', async ({ page }) => {
  await signIn(page, state.manager);

  await page.goto('/dashboard?de=2001-01-01&ate=2001-01-31');

  await expect(page.getByText('Período: 01/01/2001 a 31/01/2001')).toBeVisible();
  await expect(page.getByText('Nenhuma movimentação no período.')).toHaveCount(2);
  const sale = page.getByRole('row').filter({ has: page.getByRole('rowheader', { name: 'Venda', exact: true }) });
  await expect(sale.getByRole('cell').nth(1)).toHaveText('0');
});

test('o admin cria, promove e desativa um usuário, e a auditoria mostra as três alterações', async ({ browser, page }) => {
  const name = `Usuário E2E ${randomUUID().slice(0, 8)}`;
  const credentials = newCredentials();
  await signIn(page, state.admin);

  await page.getByRole('link', { name: 'Usuários' }).click();
  await page.getByRole('link', { name: 'Novo usuário' }).click();
  await expect(page.getByRole('heading', { name: 'Novo usuário' })).toBeVisible();
  await page.getByLabel('Nome', { exact: true }).fill(name);
  await page.getByLabel('E-mail', { exact: true }).fill(credentials.email);
  await choose(page, 'Perfil', 'Operador');
  await page.getByLabel('Senha inicial', { exact: true }).fill(credentials.password);
  await page.getByRole('button', { name: 'Salvar' }).click();
  await expect(page).toHaveURL(/\/usuarios$/);
  const row = page.getByRole('row').filter({ hasText: name });
  await expect(row).toContainText('Operador');
  const id = Number(/\/usuarios\/(\d+)\/editar/.exec((await row.getByRole('link', { name: 'Editar' }).getAttribute('href')) ?? '')?.[1]);

  const other = await browser.newContext();
  const userPage = await other.newPage();
  await signIn(userPage, credentials);
  await expect(userPage).toHaveURL(/\/estoque$/);

  await row.getByRole('link', { name: 'Editar' }).click();
  await expect(page.getByRole('heading', { name: 'Editar usuário' })).toBeVisible();
  await expect(page.getByLabel('Nome', { exact: true })).toHaveValue(name);
  await choose(page, 'Perfil', 'Gerente');
  await page.getByRole('button', { name: 'Salvar' }).click();
  await expect(page).toHaveURL(/\/usuarios$/);
  await expect(row).toContainText('Gerente');

  await row.getByRole('button', { name: 'Desativar' }).click();
  await expect(row).toContainText('Inativo');

  // o servidor recusa o token de quem foi desativado e a renovação também, então a próxima ação leva ao login
  await userPage.getByRole('link', { name: 'Movimentações' }).click();
  await expect(userPage).toHaveURL(/\/login/);
  await other.close();

  await page.goto(`/auditoria?entidade=usuario&id=${id}`);
  const records = page.locator('tr[data-record]');
  await expect(records).toHaveCount(3);
  await expect(records.nth(0)).toContainText('Desativação');
  await expect(records.nth(1)).toContainText('Alteração');
  await expect(records.nth(1)).toContainText('Perfil de Operador para Gerente');
  await expect(records.nth(2)).toContainText('Criação');
  for (const record of await records.all()) {
    await expect(record).toContainText('Administrador');
  }
});

test('quem troca a própria senha sai e entra de novo com a nova', async ({ page, request }) => {
  const credentials = newCredentials();
  const token = await apiToken(request, state.admin);
  const created = await request.post('/api/v1/users', {
    headers: { Authorization: `Bearer ${token}` },
    data: { name: 'Senha E2E', email: credentials.email, role: 'OPERATOR', password: credentials.password },
  });
  expect(created.ok()).toBe(true);
  const newPassword = randomBytes(12).toString('hex');
  await signIn(page, credentials);

  await page.getByRole('link', { name: 'Minha senha' }).click();
  await page.getByLabel('Senha atual', { exact: true }).fill(credentials.password);
  await page.getByLabel('Nova senha', { exact: true }).fill(newPassword);
  await page.getByLabel('Repita a nova senha', { exact: true }).fill(newPassword);
  await page.getByRole('button', { name: 'Trocar senha' }).click();

  await expect(page).toHaveURL(/\/login\?senha=alterada$/);
  await expect(page.getByText('Senha alterada. Entre com a nova senha.')).toBeVisible();
  await signIn(page, { email: credentials.email, password: newPassword });
  await expect(page).toHaveURL(/\/estoque$/);
});

test('o gerente não vê Usuários nem Auditoria', async ({ page }) => {
  await signIn(page, state.manager);

  await expect(page.getByRole('link', { name: 'Minha senha' })).toBeVisible();
  await expect(page.getByRole('link', { name: 'Usuários' })).toHaveCount(0);
  await expect(page.getByRole('link', { name: 'Auditoria' })).toHaveCount(0);
  await page.goto('/usuarios');
  await expect(page).toHaveURL(/\/acesso-negado$/);
});
