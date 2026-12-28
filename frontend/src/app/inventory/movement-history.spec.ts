import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting, TestRequest } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { HarnessLoader } from '@angular/cdk/testing';
import { TestbedHarnessEnvironment } from '@angular/cdk/testing/testbed';
import { MatSelectHarness } from '@angular/material/select/testing';
import { MatTableHarness } from '@angular/material/table/testing';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { CurrentUser } from '../core/auth/auth-api';
import { Session } from '../core/auth/session';
import { Role } from '../core/format/labels';
import { Page } from '../core/http/page';
import { User } from '../users/users-api';
import { Movement } from './inventory-api';
import { MovementHistory } from './movement-history';

const sale: Movement = {
  id: 1001,
  productId: 42,
  sku: 'CAF-001',
  productName: 'Café em grãos',
  type: 'OUTBOUND',
  reason: 'SALE',
  quantityDelta: -1.5,
  balanceBefore: 4,
  balanceAfter: 2.5,
  countedQuantity: null,
  unitCost: null,
  notes: null,
  createdBy: 7,
  createdByName: 'Ana Souza',
  occurredAt: '2026-12-26T12:00:00Z',
  supplierId: null,
  supplierName: null,
};

const ana: User = {
  id: 7,
  name: 'Ana Souza',
  email: 'ana@stockflow.example',
  role: 'OPERATOR',
  active: true,
  createdAt: '',
  updatedAt: '',
  version: 0,
};

function page<T>(content: T[]): Page<T> {
  return { content, page: 0, size: 20, totalElements: content.length, totalPages: 1 };
}

function userWith(role: Role): CurrentUser {
  return { id: 7, name: 'Ana Souza', email: 'ana@stockflow.example', role, active: true, createdAt: '' };
}

function settle(): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve));
}

describe('MovementHistory', () => {
  let harness: RouterTestingHarness;
  let backend: HttpTestingController;
  let router: Router;
  let loader: HarnessLoader;
  let element: HTMLElement;

  async function open(url = '/movimentacoes', role: Role = 'OPERATOR'): Promise<void> {
    TestBed.inject(Session).signIn('token', userWith(role));
    await harness.navigateByUrl(url);
    element = harness.routeNativeElement as HTMLElement;
    loader = TestbedHarnessEnvironment.loader(harness.fixture);
    if (role === 'ADMIN') {
      backend.expectOne((r) => r.url === '/api/v1/users').flush(page([ana]));
    }
  }

  function movementsRequest(): TestRequest {
    return backend.expectOne((r) => r.url === '/api/v1/stock-movements');
  }

  async function respond(content: Movement[]): Promise<void> {
    movementsRequest().flush(page(content));
    await settle();
    harness.detectChanges();
  }

  function params(request: TestRequest): Record<string, string | null> {
    const keys = request.request.params.keys();
    return Object.fromEntries(keys.map((key) => [key, request.request.params.get(key)]));
  }

  function clickOption(text: string): void {
    const option = Array.from(document.querySelectorAll<HTMLElement>('mat-option')).find(
      (candidate) => candidate.textContent?.trim() === text,
    );
    if (!option) {
      throw new Error(`opção ${text} não encontrada`);
    }
    option.click();
  }

  function buttons(): string[] {
    return Array.from(element.querySelectorAll('.page-header a'), (link) => link.textContent?.trim() ?? '');
  }

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: 'movimentacoes', component: MovementHistory }]),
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

  it('should list each movement in brasilia time with signed quantity, balances and author', async () => {
    await open();
    await respond([sale]);

    const cells = await (await loader.getHarness(MatTableHarness)).getCellTextByColumnName();

    expect(cells['occurredAt'].text).toEqual(['26/12/2026 09:00']);
    expect(element.querySelector('table')?.getAttribute('aria-label')).toBe('Movimentações');
    expect(cells['product'].text).toEqual(['CAF-001 · Café em grãos']);
    expect(cells['type'].text).toEqual(['Saída']);
    expect(cells['reason'].text).toEqual(['Venda']);
    expect(cells['quantityDelta'].text).toEqual(['-1,5']);
    expect(cells['balanceBefore'].text).toEqual(['4']);
    expect(cells['balanceAfter'].text).toEqual(['2,5']);
    expect(cells['createdByName'].text).toEqual(['Ana Souza']);
  });

  it('should open the detail from each row and offer no edit or delete', async () => {
    await open();
    await respond([sale]);

    const row = element.querySelector('tr[mat-row]');
    expect(row?.querySelector('a')?.getAttribute('href')).toBe('/movimentacoes/1001');
    expect(row?.textContent).not.toMatch(/Editar|Excluir/);
  });

  it('should read every filter and the page from the address', async () => {
    await open('/movimentacoes?tipo=saida&motivo=SALE&de=2026-12-01&ate=2026-12-31&pagina=2');

    const request = movementsRequest();
    expect(params(request)).toEqual({
      type: 'OUTBOUND',
      reason: 'SALE',
      from: '2026-12-01T03:00:00.000Z',
      to: '2027-01-01T03:00:00.000Z',
      page: '1',
      size: '20',
    });
    request.flush(page([]));
  });

  it('should filter by product given in the address', async () => {
    await open('/movimentacoes?produto=42');

    backend.expectOne('/api/v1/products/42').flush({ id: 42, sku: 'CAF-001', name: 'Café', unit: 'KG', active: true });
    const request = movementsRequest();
    expect(request.request.params.get('productId')).toBe('42');
    request.flush(page([]));
  });

  it('should offer only the reasons of the chosen type and put the choice in the address', async () => {
    await open();
    await respond([]);

    const type = await loader.getHarness(MatSelectHarness.with({ selector: '[name="type"]' }));
    await type.open();
    // clique direto: o harness esperaria a tela estabilizar, e a requisição pendente só o teste responde
    clickOption('Entrada');
    await settle();
    expect(router.url).toBe('/movimentacoes?tipo=entrada');
    await respond([]);

    const reason = await loader.getHarness(MatSelectHarness.with({ selector: '[name="reason"]' }));
    await reason.open();
    const options = await Promise.all((await reason.getOptions()).map((option) => option.getText()));
    expect(options).toEqual(['Todos', 'Compra', 'Devolução de cliente']);
    await reason.close();
  });

  it('should put the period in the address as days', async () => {
    await open();
    await respond([]);

    const from = element.querySelector<HTMLInputElement>('input[name="from"]');
    if (!from) {
      throw new Error('campo de início não encontrado');
    }
    from.value = '2026-12-01';
    from.dispatchEvent(new Event('change'));
    await settle();

    expect(router.url).toBe('/movimentacoes?de=2026-12-01');
    movementsRequest().flush(page([]));
  });

  it('should let the admin pick any user from the list', async () => {
    await open('/movimentacoes?usuario=7', 'ADMIN');

    expect(movementsRequest().request.params.get('userId')).toBe('7');
  });

  it('should let the others see only their own movements', async () => {
    await open('/movimentacoes', 'MANAGER');
    await respond([]);

    element.querySelector<HTMLInputElement>('mat-checkbox input')?.click();
    await settle();

    expect(router.url).toBe('/movimentacoes?minhas=1');
    expect(movementsRequest().request.params.get('userId')).toBe('7');
  });

  it('should offer new inbound and outbound to everyone and new adjustment to who can manage', async () => {
    await open('/movimentacoes', 'OPERATOR');
    await respond([]);
    expect(buttons()).toEqual(['Nova entrada', 'Nova saída']);

    await open('/movimentacoes?pagina=2', 'MANAGER');
    await respond([]);
    expect(buttons()).toEqual(['Nova entrada', 'Nova saída', 'Novo ajuste']);
    expect(Array.from(element.querySelectorAll('.page-header a'), (a) => a.getAttribute('href'))).toEqual([
      '/movimentacoes/nova?tipo=entrada',
      '/movimentacoes/nova?tipo=saida',
      '/movimentacoes/nova?tipo=ajuste',
    ]);
  });

  it('should say when no movement was found', async () => {
    await open();
    await respond([]);

    expect(element.querySelector('[role="status"]')?.textContent).toContain('Nenhuma movimentação encontrada.');
  });
});
