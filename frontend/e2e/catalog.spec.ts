import { randomUUID } from 'node:crypto';
import { expect, Page, test } from '@playwright/test';
import { apiToken, signIn } from './support/session';
import { readState } from './support/state';

const state = readState();

// nomes únicos por execução, para os testes não dependerem da ordem nem uns dos outros
function unique(prefix: string): string {
  return `${prefix} ${randomUUID().slice(0, 8)}`;
}

async function choose(page: Page, label: string, option: string): Promise<void> {
  await page.getByRole('combobox', { name: label }).click();
  await page.getByRole('option', { name: option, exact: true }).click();
}

test('o gerente monta categoria, subcategoria, fornecedor e produto pelas telas', async ({ page }) => {
  const root = unique('Hortifruti');
  const child = unique('Verduras');
  const sku = `E2E-${randomUUID().slice(0, 8)}`.toUpperCase();
  await signIn(page, state.manager);

  await page.getByRole('link', { name: 'Categorias' }).click();
  await page.getByRole('button', { name: 'Nova categoria' }).click();
  await page.getByRole('dialog').getByLabel('Nome', { exact: true }).fill(root);
  await page.getByRole('dialog').getByRole('button', { name: 'Salvar' }).click();
  await expect(page.getByRole('dialog')).toHaveCount(0);
  const rootNode = page.locator('.node').filter({ hasText: root });
  await expect(rootNode).toContainText('Ativa');

  await rootNode.getByRole('button', { name: 'Nova subcategoria' }).click();
  await expect(page.getByRole('dialog').getByRole('heading')).toHaveText('Nova subcategoria');
  await page.getByRole('dialog').getByLabel('Nome', { exact: true }).fill(child);
  await page.getByRole('dialog').getByRole('button', { name: 'Salvar' }).click();
  await expect(page.locator('.node.child').filter({ hasText: child })).toBeVisible();

  await page.getByRole('link', { name: 'Fornecedores' }).click();
  await page.getByRole('link', { name: 'Novo fornecedor' }).click();
  // as listas também têm campos de busca com rótulos parecidos: só digita depois que o formulário abriu
  await expect(page.getByRole('heading', { name: 'Novo fornecedor' })).toBeVisible();
  await page.getByLabel('Razão social', { exact: true }).fill(unique('Sítio Verde Ltda'));
  await page.getByLabel('CNPJ (opcional)').fill('11.222.333/0001-82');
  await page.getByRole('button', { name: 'Salvar' }).click();
  await expect(page.getByText('CNPJ inválido')).toBeVisible();
  await expect(page).toHaveURL(/\/fornecedores\/novo$/);
  await page.getByLabel('CNPJ (opcional)').fill('33.000.167/0001-01');
  await page.getByRole('button', { name: 'Salvar' }).click();
  await expect(page).toHaveURL(/\/fornecedores$/);

  await page.getByRole('link', { name: 'Produtos' }).click();
  await page.getByRole('link', { name: 'Novo produto' }).click();
  await expect(page.getByRole('heading', { name: 'Novo produto' })).toBeVisible();
  await page.getByLabel('SKU', { exact: true }).fill(sku);
  await page.getByLabel('Nome', { exact: true }).fill('Alface crespa');
  await choose(page, 'Unidade', 'UN');
  await choose(page, 'Categoria', `${root} › ${child}`);
  await page.getByLabel('Preço de venda (opcional)').fill('3,49');
  await page.getByRole('button', { name: 'Salvar' }).click();

  await expect(page).toHaveURL(/\/produtos\/\d+$/);
  await expect(page.getByText(`${sku} · Alface crespa`)).toBeVisible();
  await expect(page.getByText(`${root} › ${child}`)).toBeVisible();
  await expect(page.getByText('R$\u00a03,49')).toBeVisible();
});

test('SKU repetido aparece no campo do SKU', async ({ page }) => {
  await signIn(page, state.manager);
  await page.goto('/produtos/novo');

  await page.getByLabel('SKU', { exact: true }).fill('E2E-UN-001');
  await page.getByLabel('Nome', { exact: true }).fill('Outra água');
  await choose(page, 'Unidade', 'UN');
  await page.getByRole('button', { name: 'Salvar' }).click();

  await expect(page.getByText('SKU já cadastrado')).toBeVisible();
  await expect(page).toHaveURL(/\/produtos\/novo$/);
});

test('duas páginas editando o mesmo produto: a segunda vê o conflito e recarrega', async ({ page, context, request }) => {
  const token = await apiToken(request, state.manager);
  const created = await request.post('/api/v1/products', {
    headers: { Authorization: `Bearer ${token}` },
    data: { sku: `E2E-${randomUUID().slice(0, 8)}`.toUpperCase(), name: 'Feijão carioca', unit: 'KG' },
  });
  expect(created.ok()).toBe(true);
  const { id } = (await created.json()) as { id: number };
  await signIn(page, state.manager);
  const other = await context.newPage();
  await page.goto(`/produtos/${id}/editar`);
  await other.goto(`/produtos/${id}/editar`);
  await expect(page.getByLabel('Nome', { exact: true })).toHaveValue('Feijão carioca');
  await expect(other.getByLabel('Nome', { exact: true })).toHaveValue('Feijão carioca');

  await page.getByLabel('Nome', { exact: true }).fill('Feijão carioca tipo 1');
  await page.getByRole('button', { name: 'Salvar' }).click();
  await expect(page).toHaveURL(new RegExp(`/produtos/${id}$`));
  await other.getByLabel('Nome', { exact: true }).fill('Feijão carioca novo');
  await other.getByRole('button', { name: 'Salvar' }).click();

  await expect(other.getByRole('alert')).toContainText('Este produto foi alterado por outra pessoa');
  await other.getByRole('button', { name: 'Recarregar dados atuais' }).click();
  await expect(other.getByLabel('Nome', { exact: true })).toHaveValue('Feijão carioca tipo 1');
  await expect(other.getByRole('alert')).toHaveCount(0);
});

test('desativar produto com saldo mostra a regra', async ({ page }) => {
  await signIn(page, state.manager);
  await page.goto('/produtos?q=E2E-UN-001');

  await page.getByRole('row').filter({ hasText: 'E2E-UN-001' }).getByRole('button', { name: 'Desativar' }).click();

  await expect(page.getByRole('alert')).toContainText('O produto só pode ser desativado com saldo zero');
  await expect(page.getByRole('row').filter({ hasText: 'E2E-UN-001' })).toContainText('Ativo');
});

test('o operador só consulta produtos e não vê categorias nem fornecedores', async ({ page }) => {
  await signIn(page, state.operator);

  const menu = page.getByRole('navigation', { name: 'Menu principal' });
  await expect(menu.getByRole('link', { name: 'Categorias' })).toHaveCount(0);
  await expect(menu.getByRole('link', { name: 'Fornecedores' })).toHaveCount(0);

  await menu.getByRole('link', { name: 'Produtos' }).click();
  await expect(page.getByRole('row').filter({ hasText: 'E2E-UN-001' })).toBeVisible();
  await expect(page.getByRole('link', { name: 'Novo produto' })).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Desativar' })).toHaveCount(0);
  await expect(page.getByRole('link', { name: 'Editar' })).toHaveCount(0);

  for (const url of ['/categorias', '/fornecedores', '/produtos/novo']) {
    await page.goto(url);
    await expect(page).toHaveURL(/\/acesso-negado$/);
  }
});
