import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting, TestRequest } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { HarnessLoader } from '@angular/cdk/testing';
import { TestbedHarnessEnvironment } from '@angular/cdk/testing/testbed';
import { MatTableHarness } from '@angular/material/table/testing';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { CurrentUser } from '../core/auth/auth-api';
import { Session } from '../core/auth/session';
import { Role } from '../core/format/labels';
import { Page } from '../core/http/page';
import { Balance } from './inventory-api';
import { StockList } from './stock-list';

const coffee: Balance = {
  productId: 42,
  sku: 'CAF-001',
  name: 'Café em grãos',
  unit: 'KG',
  quantity: 2.5,
  minQuantity: 5,
  belowMinimum: true,
  active: true,
  updatedAt: '2026-12-26T12:00:00Z',
};

const water: Balance = {
  productId: 43,
  sku: 'AGU-500',
  name: 'Água mineral 500 ml',
  unit: 'UN',
  quantity: 1234,
  minQuantity: 10,
  belowMinimum: false,
  active: true,
  updatedAt: '2026-12-26T12:00:00Z',
};

const discontinued: Balance = { ...water, productId: 44, sku: 'OLD-001', name: 'Descontinuado', active: false };

function page(content: Balance[], totalElements = content.length): Page<Balance> {
  return { content, page: 0, size: 20, totalElements, totalPages: Math.ceil(totalElements / 20) };
}

function userWith(role: Role): CurrentUser {
  return { id: 7, name: 'Ana', email: 'ana@stockflow.example', role, active: true, createdAt: '' };
}

function settle(): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve));
}

describe('StockList', () => {
  let harness: RouterTestingHarness;
  let backend: HttpTestingController;
  let router: Router;
  let loader: HarnessLoader;

  async function open(url = '/estoque', role: Role = 'OPERATOR'): Promise<HTMLElement> {
    TestBed.inject(Session).signIn('token', userWith(role));
    await harness.navigateByUrl(url);
    loader = TestbedHarnessEnvironment.loader(harness.fixture);
    return harness.routeNativeElement as HTMLElement;
  }

  function balancesRequest(): TestRequest {
    return backend.expectOne((request) => request.url === '/api/v1/inventory');
  }

  async function respond(content: Balance[], totalElements?: number): Promise<void> {
    balancesRequest().flush(page(content, totalElements));
    await settle();
    harness.detectChanges();
  }

  function rowOf(element: HTMLElement, sku: string): HTMLElement {
    const row = Array.from(element.querySelectorAll<HTMLElement>('tr[mat-row]')).find((tr) =>
      tr.textContent?.includes(sku),
    );
    if (!row) {
      throw new Error(`linha ${sku} não encontrada`);
    }
    return row;
  }

  function actionsOf(row: HTMLElement): string[] {
    return Array.from(row.querySelectorAll('a'), (link) => link.textContent?.trim() ?? '');
  }

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: 'estoque', component: StockList }]),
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

  it('should show each balance formatted, flagging the ones below the minimum', async () => {
    const element = await open();
    await respond([coffee, water]);

    const table = await loader.getHarness(MatTableHarness);
    const rows = await table.getCellTextByColumnName();

    expect(rows['sku'].text).toEqual(['CAF-001', 'AGU-500']);
    expect(element.querySelector('table')?.getAttribute('aria-label')).toBe('Saldos do estoque');
    expect(rows['name'].text).toEqual(['Café em grãos', 'Água mineral 500 ml']);
    expect(rows['unit'].text).toEqual(['KG', 'UN']);
    expect(rows['quantity'].text).toEqual(['2,5', '1.234']);
    expect(rows['minQuantity'].text).toEqual(['5', '10']);
    expect(rows['status'].text).toEqual(['Estoque baixo', '']);
  });

  it('should offer inbound and outbound to everyone and adjustment only to who can manage', async () => {
    const operatorView = await open('/estoque', 'OPERATOR');
    await respond([coffee]);
    expect(actionsOf(rowOf(operatorView, 'CAF-001'))).toEqual(['Entrada', 'Saída']);

    const managerView = await open('/estoque?q=caf', 'MANAGER');
    await respond([coffee]);
    expect(actionsOf(rowOf(managerView, 'CAF-001'))).toEqual(['Entrada', 'Saída', 'Ajuste']);
  });

  it('should open the movement form with the product filled in', async () => {
    const element = await open('/estoque', 'ADMIN');
    await respond([coffee]);

    const links = Array.from(rowOf(element, 'CAF-001').querySelectorAll('a'), (link) => link.getAttribute('href'));

    expect(links).toEqual([
      '/movimentacoes/nova?tipo=entrada&produto=42&origem=estoque',
      '/movimentacoes/nova?tipo=saida&produto=42&origem=estoque',
      '/movimentacoes/nova?tipo=ajuste&produto=42&origem=estoque',
    ]);
  });

  it('should mark an inactive product and offer no action', async () => {
    const element = await open('/estoque', 'ADMIN');
    await respond([discontinued]);

    const row = rowOf(element, 'OLD-001');
    expect(row.textContent).toContain('Inativo');
    expect(actionsOf(row)).toEqual([]);
  });

  it('should read search, filter and page from the address when it opens', async () => {
    await open('/estoque?q=caf%C3%A9&baixo=1&pagina=3');

    const request = balancesRequest();
    expect(request.request.params.get('q')).toBe('café');
    expect(request.request.params.get('belowMinimum')).toBe('true');
    expect(request.request.params.get('page')).toBe('2');
    expect(request.request.params.get('size')).toBe('20');
    request.flush(page([]));
  });

  it('should put the search in the address and go back to the first page', async () => {
    const element = await open('/estoque?pagina=2');
    await respond([coffee], 40);

    const input = element.querySelector<HTMLInputElement>('input[name="q"]');
    if (!input) {
      throw new Error('campo de busca não encontrado');
    }
    input.value = 'água';
    input.dispatchEvent(new Event('input'));
    element.querySelector('form')?.dispatchEvent(new Event('submit'));
    await settle();

    expect(router.url).toBe('/estoque?q=%C3%A1gua');
    balancesRequest().flush(page([]));
  });

  it('should put the low stock filter and the page in the address', async () => {
    const element = await open();
    await respond([coffee], 45);

    // clique direto: o harness esperaria a tela estabilizar, e a requisição pendente só o teste responde
    element.querySelector<HTMLButtonElement>('mat-slide-toggle button')?.click();
    await settle();
    expect(router.url).toBe('/estoque?baixo=1');
    await respond([coffee], 45);

    element.querySelector<HTMLButtonElement>('.mat-mdc-paginator-navigation-next')?.click();
    await settle();
    expect(router.url).toBe('/estoque?baixo=1&pagina=2');
    balancesRequest().flush(page([coffee], 45));
  });

  it('should say when no product was found', async () => {
    const element = await open('/estoque?q=nada');
    await respond([]);

    expect(element.querySelector('[role="status"]')?.textContent).toContain('Nenhum produto encontrado.');
  });

  it('should explain a network failure and try again on request', async () => {
    const element = await open();
    balancesRequest().error(new ProgressEvent('error'));
    await settle();
    harness.detectChanges();

    expect(element.querySelector('[role="alert"]')?.textContent).toContain(
      'Não foi possível falar com o servidor',
    );
    const retry = Array.from(element.querySelectorAll('button')).find(
      (button) => button.textContent?.trim() === 'Tentar de novo',
    );
    retry?.click();
    await settle();

    await respond([coffee]);
    expect(element.querySelector('[role="alert"]')).toBeNull();
  });
});
