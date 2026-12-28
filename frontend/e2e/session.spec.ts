import { expect, test } from '@playwright/test';
import { signIn, signOut } from './support/session';
import { readState } from './support/state';

const state = readState();

test('o proxy da aplicação alcança a api', async ({ request }) => {
  const response = await request.post('/api/v1/auth/login', { data: state.admin });

  expect(response.status()).toBe(200);
});

test('cada perfil entra na sua tela inicial', async ({ browser }) => {
  const homes = [
    { credentials: state.operator, url: /\/estoque$/, heading: 'Estoque' },
    { credentials: state.manager, url: /\/dashboard$/, heading: 'Dashboard' },
    { credentials: state.admin, url: /\/dashboard$/, heading: 'Dashboard' },
  ];
  for (const { credentials, url, heading } of homes) {
    const context = await browser.newContext();
    const page = await context.newPage();

    await signIn(page, credentials);

    await expect(page).toHaveURL(url);
    await expect(page.getByRole('heading', { name: heading, exact: true })).toBeVisible();
    await expect(page.getByText('Página não encontrada')).toHaveCount(0);
    await context.close();
  }
});

test('credencial errada mostra uma mensagem só, sem dizer qual campo errou', async ({ page }) => {
  await page.goto('/login');
  await page.getByLabel('E-mail').fill(state.operator.email);
  await page.getByLabel('Senha').fill('senha-errada-123');
  await page.getByRole('button', { name: 'Entrar' }).click();

  await expect(page.getByRole('alert')).toHaveText('Credenciais inválidas.');
  await expect(page).toHaveURL(/\/login/);
  await expect(page.getByLabel('E-mail')).toHaveValue(state.operator.email);
});

test('depois de sair, voltar no navegador leva ao login sem mostrar dados', async ({ page }) => {
  await signIn(page, state.operator);
  await expect(page.getByText('E2E-UN-001')).toBeVisible();

  await signOut(page);
  await page.goBack();

  await expect(page).toHaveURL(/\/login/);
  await expect(page.getByText('E2E-UN-001')).toHaveCount(0);
});

test('recarregar a página mantém a sessão e a tela', async ({ page }) => {
  await signIn(page, state.operator);
  await page.getByRole('link', { name: 'Movimentações' }).click();
  await expect(page).toHaveURL(/\/movimentacoes$/);

  await page.reload();

  await expect(page).toHaveURL(/\/movimentacoes$/);
  await expect(page.getByRole('heading', { name: 'Movimentações' })).toBeVisible();
});

test('credencial curta expirada é renovada uma vez e a ação termina sem ir ao login', async ({ page }) => {
  await signIn(page, state.operator);
  let refreshes = 0;
  page.on('request', (request) => {
    if (request.url().endsWith('/api/v1/auth/refresh')) {
      refreshes++;
    }
  });
  let rejected = false;
  await page.route((url) => url.pathname === '/api/v1/stock-movements', async (route) => {
    if (!rejected) {
      rejected = true;
      await route.fulfill({ status: 401, contentType: 'application/problem+json', body: '{"type":"/problems/unauthorized"}' });
      return;
    }
    await route.continue();
  });

  await page.getByRole('link', { name: 'Movimentações' }).click();

  await expect(page.getByRole('heading', { name: 'Movimentações' })).toBeVisible();
  await expect(page.getByRole('table').or(page.getByText('Nenhuma movimentação encontrada.'))).toBeVisible();
  expect(rejected).toBe(true);
  expect(refreshes).toBe(1);
  await expect(page).toHaveURL(/\/movimentacoes$/);
});

test('sair numa aba leva a outra ao login', async ({ context }) => {
  const first = await context.newPage();
  await signIn(first, state.operator);
  const second = await context.newPage();
  await second.goto('/movimentacoes');
  await expect(second.getByRole('heading', { name: 'Movimentações' })).toBeVisible();

  await signOut(first);

  // a outra aba vai ao login sozinha, sem esperar uma ação de quem a usa
  await expect(second).toHaveURL(/\/login/);
  await expect(second.getByText('E2E-UN-001')).toHaveCount(0);
});

test('o cookie de renovação é de sessão e um navegador novo pede login', async ({ browser, page }) => {
  await signIn(page, state.operator);

  const cookie = (await page.context().cookies()).find((candidate) => candidate.name === 'refresh_token');
  // expires -1 é cookie de sessão: o navegador o descarta ao fechar (fr-003a)
  expect(cookie?.expires).toBe(-1);
  expect(cookie?.httpOnly).toBe(true);

  const fresh = await browser.newContext();
  const other = await fresh.newPage();
  await other.goto('/estoque');
  await expect(other).toHaveURL(/\/login/);
  await fresh.close();
});

test('o operador que digita o endereço do ajuste vê o acesso negado', async ({ page }) => {
  await signIn(page, state.operator);

  await page.goto(`/movimentacoes/nova?tipo=ajuste&produto=${state.products.unit}`);

  await expect(page).toHaveURL(/\/acesso-negado$/);
  await expect(page.getByText('Seu perfil não permite acessar esta tela.')).toBeVisible();
});
