import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting, TestRequest } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { MovementReason, MovementType } from '../core/format/labels';
import { Dashboard, SummaryRow } from './dashboard-api';
import { DashboardPage } from './dashboard';

const reasons: [MovementType, MovementReason][] = [
  ['INBOUND', 'PURCHASE'],
  ['INBOUND', 'CUSTOMER_RETURN'],
  ['OUTBOUND', 'SALE'],
  ['OUTBOUND', 'LOSS'],
  ['OUTBOUND', 'DAMAGE'],
  ['OUTBOUND', 'INTERNAL_USE'],
  ['OUTBOUND', 'RETURN_TO_SUPPLIER'],
  ['ADJUSTMENT', 'INVENTORY_COUNT'],
];

function summary(counts: Partial<Record<MovementReason, [number, number]>>): SummaryRow[] {
  return reasons.map(([type, reason]) => {
    const [movements, quantity] = counts[reason] ?? [0, 0];
    return reason === 'INVENTORY_COUNT'
      ? { type, reason, movements, quantity, increased: movements ? 30 : 0, decreased: movements ? 12.5 : 0 }
      : { type, reason, movements, quantity };
  });
}

const dashboard: Dashboard = {
  period: { from: '2026-11-26T12:00:00Z', to: '2026-12-26T12:00:00Z' },
  activeProducts: 1284,
  stockValue: { amount: 152340.5, label: 'valor estimado (custo de cadastro)', productsWithoutCost: 12 },
  lowStock: {
    total: 37,
    items: [{ productId: 42, sku: 'CAF-001', name: 'Café em grãos', balance: 2.5, minQuantity: 5, shortfall: 2.5 }],
  },
  latestMovements: [
    {
      id: 1001,
      productId: 42,
      sku: 'CAF-001',
      productName: 'Café em grãos',
      type: 'OUTBOUND',
      reason: 'SALE',
      quantityDelta: -2,
      balanceBefore: 4.5,
      balanceAfter: 2.5,
      createdBy: 7,
      createdByName: 'Ana Souza',
      occurredAt: '2026-12-26T12:00:00Z',
    },
  ],
  topProducts: [
    { productId: 42, sku: 'CAF-001', name: 'Café em grãos', active: true, movements: 58 },
    { productId: 44, sku: 'OLD-001', name: 'Descontinuado', active: false, movements: 29 },
  ],
  movementSummary: summary({ PURCHASE: [10, 400], SALE: [214, 913], INVENTORY_COUNT: [5, 42.5] }),
};

const empty: Dashboard = {
  ...dashboard,
  latestMovements: [],
  topProducts: [],
  movementSummary: summary({}),
};

function settle(): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve));
}

describe('DashboardPage', () => {
  let harness: RouterTestingHarness;
  let backend: HttpTestingController;
  let router: Router;
  let element: HTMLElement;

  async function open(url = '/dashboard', response: Dashboard = dashboard): Promise<TestRequest> {
    await harness.navigateByUrl(url);
    element = harness.routeNativeElement as HTMLElement;
    const request = dashboardRequest();
    request.flush(response);
    await settle();
    harness.detectChanges();
    return request;
  }

  function dashboardRequest(): TestRequest {
    return backend.expectOne((r) => r.url === '/api/v1/dashboard');
  }

  function section(title: string): HTMLElement {
    const found = Array.from(element.querySelectorAll<HTMLElement>('section')).find(
      (candidate) => candidate.querySelector('h2')?.textContent?.trim().startsWith(title),
    );
    if (!found) {
      throw new Error(`seção ${title} não encontrada`);
    }
    return found;
  }

  function summaryRow(label: string): HTMLElement {
    const row = Array.from(section('Resumo por motivo').querySelectorAll<HTMLElement>('tr')).find(
      (tr) => tr.querySelector('th')?.textContent?.trim() === label,
    );
    if (!row) {
      throw new Error(`linha ${label} não encontrada`);
    }
    return row;
  }

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: 'dashboard', component: DashboardPage }]),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    });
    harness = await RouterTestingHarness.create();
    backend = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
  });

  afterEach(() => {
    backend.verify();
  });

  it('should ask for the default period and show the period the api used', async () => {
    const request = await open();

    expect(request.request.params.keys()).toEqual([]);
    expect(element.textContent).toContain('26/11/2026 a 26/12/2026');
  });

  it('should send the days chosen in the address as a period in utc', async () => {
    await harness.navigateByUrl('/dashboard?de=2026-12-01&ate=2026-12-31');

    const request = dashboardRequest();
    expect(request.request.params.get('from')).toBe('2026-12-01T03:00:00.000Z');
    expect(request.request.params.get('to')).toBe('2027-01-01T03:00:00.000Z');
    request.flush({ ...dashboard, period: { from: '2026-12-01T03:00:00Z', to: '2027-01-01T03:00:00Z' } });
    await settle();
    harness.detectChanges();
    element = harness.routeNativeElement as HTMLElement;
    expect(element.textContent).toContain('01/12/2026 a 31/12/2026');
  });

  it('should put the days typed in the address', async () => {
    await open();

    const from = element.querySelector<HTMLInputElement>('input[name="from"]');
    if (!from) {
      throw new Error('campo de início não encontrado');
    }
    from.value = '2026-12-01';
    from.dispatchEvent(new Event('change'));
    await settle();

    expect(router.url).toBe('/dashboard?de=2026-12-01');
    dashboardRequest().flush(dashboard);
  });

  it('should show active products and the stock value with the label of the api', async () => {
    await open();

    expect(section('Produtos ativos').textContent).toContain('1.284');
    const value = section('Valor do estoque').textContent ?? '';
    expect(value).toContain('R$\u00a0152.340,50');
    expect(value).toContain('valor estimado (custo de cadastro)');
    expect(value).toContain('12 produtos com saldo estão sem custo e ficaram fora do valor');
  });

  it('should not warn about products without cost when there is none', async () => {
    await open('/dashboard', { ...dashboard, stockValue: { ...dashboard.stockValue, productsWithoutCost: 0 } });

    expect(section('Valor do estoque').textContent).not.toContain('sem custo');
  });

  it('should list the low stock with its total and link to the whole list', async () => {
    await open();

    const low = section('Estoque baixo');
    expect(low.querySelector('h2')?.textContent).toContain('37');
    expect(low.textContent).toContain('CAF-001 · Café em grãos');
    expect(low.textContent).toContain('faltam 2,5');
    const all = Array.from(low.querySelectorAll('a')).find((link) => link.textContent?.trim() === 'Ver todos');
    expect(all?.getAttribute('href')).toBe('/estoque?baixo=1');
  });

  it('should list the latest movements with product, author and brasilia time', async () => {
    await open();

    const latest = section('Últimas movimentações').textContent ?? '';
    expect(latest).toContain('Café em grãos');
    expect(latest).toContain('Ana Souza');
    expect(latest).toContain('26/12/2026 09:00');
    expect(latest).toContain('Venda');
    expect(latest).toContain('-2');
  });

  it('should rank the top products flagging the inactive ones', async () => {
    await open();

    const items = Array.from(section('Mais movimentados').querySelectorAll('li'), (li) => li.textContent ?? '');
    expect(items[0]).toContain('CAF-001 · Café em grãos');
    expect(items[0]).toContain('58');
    expect(items[0]).not.toContain('Inativo');
    expect(items[1]).toContain('Inativo');
  });

  it('should summarize the eight reasons with counts, quantities and proportional bars', async () => {
    await open();

    expect(section('Resumo por motivo').querySelectorAll('tbody tr').length).toBe(8);
    expect(section('Resumo por motivo').querySelector('table')?.getAttribute('aria-label')).toBe('Resumo por motivo');
    expect(summaryRow('Venda').textContent).toContain('214');
    expect(summaryRow('Venda').textContent).toContain('913');
    expect(summaryRow('Venda').querySelector<HTMLElement>('.bar')?.style.width).toBe('100%');
    // o navegador guarda a largura com 4 casas
    const purchase = parseFloat(summaryRow('Compra').querySelector<HTMLElement>('.bar')?.style.width ?? '');
    expect(purchase).toBeCloseTo((10 / 214) * 100, 2);
    expect(summaryRow('Perda ou furto').textContent).toContain('0');
    const count = summaryRow('Contagem física').textContent ?? '';
    expect(count).toContain('acréscimos 30');
    expect(count).toContain('reduções 12,5');
  });

  it('should count the movements of the period and split them by type', async () => {
    await open();

    const movements = section('Movimentações no período').textContent ?? '';
    expect(movements).toContain('229');
    expect(movements).toContain('10 entradas · 214 saídas · 5 ajustes');
  });

  it('should highlight the products below the minimum only when there is any', async () => {
    await open();

    expect(section('Abaixo do mínimo').textContent).toContain('37');
    expect(section('Abaixo do mínimo').classList).toContain('alert');
  });

  it('should not highlight the products below the minimum when there is none', async () => {
    await open('/dashboard', { ...dashboard, lowStock: { total: 0, items: [] } });

    expect(section('Abaixo do mínimo').classList).not.toContain('alert');
    expect(section('Estoque baixo').textContent).toContain('Nenhum produto abaixo do mínimo');
  });

  it('should show the latest movements in a table with the type and the signed quantity highlighted', async () => {
    await open();

    const table = section('Últimas movimentações').querySelector('table');
    expect(table?.getAttribute('aria-label')).toBe('Últimas movimentações');
    const row = table?.querySelector('tbody tr');
    expect(row?.querySelector('.type')?.textContent?.trim()).toBe('Saída');
    expect(row?.querySelector('.type')?.classList).toContain('outbound');
    expect(row?.querySelector('.delta')?.classList).toContain('negative');
    expect(row?.querySelector('a')?.getAttribute('href')).toBe('/movimentacoes/1001');
  });

  it('should size the ranking bars against the most moved product', async () => {
    await open();

    const bars = Array.from(section('Mais movimentados').querySelectorAll<HTMLElement>('.bar'), (bar) => bar.style.width);
    expect(bars).toEqual(['100%', '50%']);
  });

  it('should show how much of the minimum the low stock still covers', async () => {
    await open();

    expect(section('Estoque baixo').querySelector<HTMLElement>('.meter > span')?.style.width).toBe('50%');
  });

  it('should show zeros and say there was no movement in an empty period', async () => {
    await open('/dashboard', empty);

    expect(section('Resumo por motivo').querySelectorAll('tbody tr').length).toBe(8);
    expect(summaryRow('Venda').querySelector<HTMLElement>('.bar')?.style.width).toBe('0%');
    expect(section('Mais movimentados').textContent).toContain('Nenhuma movimentação no período');
    expect(section('Resumo por motivo').textContent).toContain('Nenhuma movimentação no período');
  });

  it('should offer to try again when the dashboard fails to load', async () => {
    await harness.navigateByUrl('/dashboard');
    element = harness.routeNativeElement as HTMLElement;
    dashboardRequest().error(new ProgressEvent('error'));
    await settle();
    harness.detectChanges();

    expect(element.querySelector('[role="alert"]')?.textContent).toContain('Não foi possível falar com o servidor');
    element.querySelector<HTMLButtonElement>('[role="alert"] button')?.click();
    await settle();
    dashboardRequest().flush(dashboard);
  });
});
