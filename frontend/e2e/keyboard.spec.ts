import { randomUUID } from 'node:crypto';
import { expect, Locator, Page, test } from '@playwright/test';
import { signIn } from './support/session';
import { readState } from './support/state';

const state = readState();

// o campo de data segue o idioma do navegador: em pt-BR os segmentos vêm em dia, mês e ano
test.use({ locale: 'pt-BR' });

async function isFocused(target: Locator): Promise<boolean> {
  return target.evaluate((element) => element === document.activeElement).catch(() => false);
}

// aperta Tab até o foco chegar ao alvo, como faz quem não usa mouse
async function tabTo(page: Page, target: Locator, limit = 60): Promise<void> {
  for (let presses = 0; presses < limit; presses++) {
    if (await isFocused(target)) {
      return;
    }
    await page.keyboard.press('Tab');
  }
  throw new Error(`o foco não chegou ao alvo em ${limit} tabs`);
}

async function expectVisibleFocus(target: Locator): Promise<void> {
  await expect(target).toBeFocused();
  const visible = await target.evaluate((element) => {
    const indicator = element.matches('.mat-focus-indicator')
      ? element
      : element.querySelector('.mat-focus-indicator');
    if (indicator) {
      const ring = getComputedStyle(indicator, '::before');
      return ring.display !== 'none' && ring.borderTopWidth !== '0px';
    }
    return getComputedStyle(element).outlineStyle !== 'none';
  });
  expect(visible).toBe(true);
}

async function chooseWithKeyboard(page: Page, label: string, option: string): Promise<void> {
  const select = page.getByRole('combobox', { name: label, exact: true });
  await tabTo(page, select);
  await page.keyboard.press('Enter');
  await expect(select).toHaveAttribute('aria-controls', /\S/);
  // o painel do select anterior pode ainda estar saindo da tela com a sua opção ativa
  const panel = page.locator(`[id="${await select.getAttribute('aria-controls')}"]`);
  const active = panel.locator('mat-option.mat-mdc-option-active');
  await expect(active).toHaveCount(1);
  for (let presses = 0; presses < 20; presses++) {
    const current = (await active.textContent())?.trim() ?? '';
    if (current === option) {
      break;
    }
    await page.keyboard.press('ArrowDown');
    // a próxima seta só depois de a tela mostrar a opção nova, senão o laço passa da opção certa
    await expect(active).not.toHaveText(current);
  }
  await page.keyboard.press('Enter');
  await expect(select).toContainText(option);
}

test('o atalho do início pula o menu e leva ao conteúdo', async ({ page }) => {
  await signIn(page, state.operator);

  await page.keyboard.press('Tab');
  const skip = page.getByRole('link', { name: 'Pular para o conteúdo' });
  await expect(skip).toBeFocused();
  await expect(skip).toBeInViewport();
  await page.keyboard.press('Enter');
  await expect(page.locator('main')).toBeFocused();
  await page.keyboard.press('Tab');

  await expect(page.getByLabel('Buscar por nome ou SKU')).toBeFocused();
});

test('o operador registra uma entrada só com o teclado', async ({ page }) => {
  await signIn(page, state.operator);

  const menuItem = page.getByRole('link', { name: 'Movimentações' });
  await tabTo(page, menuItem);
  await expectVisibleFocus(menuItem);
  await page.keyboard.press('Enter');
  await expect(page.getByRole('heading', { level: 1, name: 'Movimentações' })).toBeFocused();

  const newInbound = page.getByRole('link', { name: 'Nova entrada' });
  await tabTo(page, newInbound);
  await expectVisibleFocus(newInbound);
  await page.keyboard.press('Enter');
  await expect(page.getByRole('heading', { level: 1, name: 'Nova entrada' })).toBeFocused();

  const product = page.getByRole('combobox', { name: 'Produto' });
  await tabTo(page, product);
  await page.keyboard.type('Água');
  await expect(page.getByRole('option', { name: 'E2E-UN-001 · Água mineral 500 ml' })).toBeVisible();
  await page.keyboard.press('ArrowDown');
  await page.keyboard.press('Enter');
  await expect(product).toHaveValue('E2E-UN-001 · Água mineral 500 ml');

  await chooseWithKeyboard(page, 'Motivo', 'Devolução de cliente');
  await tabTo(page, page.getByLabel('Quantidade', { exact: true }));
  await page.keyboard.type('2');
  const register = page.getByRole('button', { name: 'Registrar' });
  await tabTo(page, register);
  await expectVisibleFocus(register);
  await page.keyboard.press('Enter');

  await expect(page.getByRole('status')).toContainText('Movimentação registrada');
});

test('o gerente cadastra um produto só com o teclado', async ({ page }) => {
  const sku = `KBD-${randomUUID().slice(0, 8)}`.toUpperCase();
  await signIn(page, state.manager);

  await tabTo(page, page.getByRole('link', { name: 'Produtos' }));
  await page.keyboard.press('Enter');
  await expect(page.getByRole('heading', { level: 1, name: 'Produtos' })).toBeFocused();
  await tabTo(page, page.getByRole('link', { name: 'Novo produto' }));
  await page.keyboard.press('Enter');
  await expect(page.getByRole('heading', { level: 1, name: 'Novo produto' })).toBeFocused();

  await tabTo(page, page.getByLabel('SKU', { exact: true }));
  await page.keyboard.type(sku);
  await tabTo(page, page.getByLabel('Nome', { exact: true }));
  await page.keyboard.type('Biscoito de polvilho');
  await chooseWithKeyboard(page, 'Unidade', 'PCT');
  await chooseWithKeyboard(page, 'Categoria', 'Mercearia');
  await tabTo(page, page.getByLabel('Preço de venda (opcional)'));
  await page.keyboard.type('6,90');
  const save = page.getByRole('button', { name: 'Salvar' });
  await tabTo(page, save);
  await expectVisibleFocus(save);
  await page.keyboard.press('Enter');

  await expect(page).toHaveURL(/\/produtos\/\d+$/);
  await expect(page.getByText(sku)).toBeVisible();
});

test('o operador filtra o histórico só com o teclado, sem perder o foco do filtro', async ({ page }) => {
  await signIn(page, state.operator);
  await tabTo(page, page.getByRole('link', { name: 'Movimentações' }));
  await page.keyboard.press('Enter');
  await expect(page.getByRole('heading', { level: 1, name: 'Movimentações' })).toBeFocused();

  await chooseWithKeyboard(page, 'Tipo', 'Entrada');
  await expect(page).toHaveURL(/tipo=entrada/);
  // mudar o filtro só troca a query string: o foco continua no campo que a pessoa usava
  await expect(page.getByRole('combobox', { name: 'Tipo', exact: true })).toBeFocused();

  await tabTo(page, page.getByLabel('De', { exact: true }));
  await page.keyboard.type('01012026');
  await page.keyboard.press('Tab');

  await expect(page).toHaveURL(/de=2026-01-01/);
  await expect(page.getByRole('table', { name: 'Movimentações' })).toBeVisible();
  await expect(page.getByRole('row').filter({ hasText: 'Entrada' }).first()).toBeVisible();
});
