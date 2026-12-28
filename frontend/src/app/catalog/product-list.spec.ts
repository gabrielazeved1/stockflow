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
import { Category, Product } from './catalog-api';
import { ProductList } from './product-list';

const coffee: Product = {
  id: 42,
  sku: 'CAF-001',
  name: 'Café em grãos',
  unit: 'KG',
  minQuantity: 5,
  description: null,
  categoryId: 2,
  costPrice: 40,
  salePrice: 65.9,
  active: true,
  version: 3,
};

const discontinued: Product = { ...coffee, id: 44, sku: 'OLD-001', name: 'Descontinuado', salePrice: null, active: false };

const drinks: Category = { id: 2, name: 'Bebidas', parentId: 1, active: true, version: 0, children: null };
const grocery: Category = { id: 1, name: 'Mercearia', parentId: null, active: true, version: 0, children: [drinks] };

function page<T>(content: T[]): Page<T> {
  return { content, page: 0, size: 20, totalElements: content.length, totalPages: 1 };
}

function userWith(role: Role): CurrentUser {
  return { id: 7, name: 'Ana', email: 'ana@stockflow.example', role, active: true, createdAt: '' };
}

function settle(): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve));
}

describe('ProductList', () => {
  let harness: RouterTestingHarness;
  let backend: HttpTestingController;
  let router: Router;
  let loader: HarnessLoader;
  let element: HTMLElement;

  async function open(url = '/produtos', role: Role = 'MANAGER'): Promise<void> {
    TestBed.inject(Session).signIn('token', userWith(role));
    await harness.navigateByUrl(url);
    element = harness.routeNativeElement as HTMLElement;
    loader = TestbedHarnessEnvironment.loader(harness.fixture);
    backend.expectOne((r) => r.url === '/api/v1/categories').flush(page([grocery]));
  }

  function productsRequest(): TestRequest {
    return backend.expectOne((r) => r.url === '/api/v1/products' && r.method === 'GET');
  }

  async function respond(content: Product[]): Promise<void> {
    productsRequest().flush(page(content));
    await settle();
    harness.detectChanges();
  }

  function rowOf(sku: string): HTMLElement {
    const row = Array.from(element.querySelectorAll<HTMLElement>('tr[mat-row]')).find((tr) =>
      tr.textContent?.includes(sku),
    );
    if (!row) {
      throw new Error(`linha ${sku} não encontrada`);
    }
    return row;
  }

  function actionsOf(row: HTMLElement): string[] {
    return Array.from(row.querySelectorAll('.actions a, .actions button'), (item) => item.textContent?.trim() ?? '');
  }

  function buttonOf(row: HTMLElement, label: string): HTMLButtonElement {
    const button = Array.from(row.querySelectorAll<HTMLButtonElement>('button')).find(
      (candidate) => candidate.textContent?.trim() === label,
    );
    if (!button) {
      throw new Error(`botão ${label} não encontrado`);
    }
    return button;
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

  function openSelect(name: string): void {
    element.querySelector<HTMLElement>(`mat-select[name="${name}"]`)?.click();
    harness.detectChanges();
  }

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: 'produtos', component: ProductList }]),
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

  it('should show sku, name, unit, sale price and status of each product', async () => {
    await open();
    await respond([coffee, discontinued]);

    const cells = await (await loader.getHarness(MatTableHarness)).getCellTextByColumnName();

    expect(cells['sku'].text).toEqual(['CAF-001', 'OLD-001']);
    expect(element.querySelector('table')?.getAttribute('aria-label')).toBe('Produtos');
    expect(cells['name'].text).toEqual(['Café em grãos', 'Descontinuado']);
    expect(cells['unit'].text).toEqual(['KG', 'KG']);
    expect(cells['salePrice'].text).toEqual(['R$\u00a065,90', '—']);
    expect(cells['status'].text).toEqual(['Ativo', 'Inativo']);
  });

  it('should read search, category, status and page from the address', async () => {
    await open('/produtos?q=caf&categoria=2&situacao=inativos&pagina=2');

    const request = productsRequest();
    expect(request.request.params.get('q')).toBe('caf');
    expect(request.request.params.get('categoryId')).toBe('2');
    expect(request.request.params.get('active')).toBe('false');
    expect(request.request.params.get('page')).toBe('1');
    request.flush(page([]));
  });

  it('should search by the typed text and go back to the first page', async () => {
    await open('/produtos?pagina=3');
    await respond([]);

    const input = element.querySelector<HTMLInputElement>('input[name="q"]');
    if (!input) {
      throw new Error('busca não encontrada');
    }
    input.value = ' café ';
    input.dispatchEvent(new Event('input'));
    input.form?.dispatchEvent(new Event('submit'));
    await settle();

    expect(router.url).toBe('/produtos?q=caf%C3%A9');
    productsRequest().flush(page([]));
  });

  it('should offer roots and subcategories as filters and put the choice in the address', async () => {
    await open();
    await respond([]);

    openSelect('category');
    const options = Array.from(document.querySelectorAll('mat-option'), (option) => option.textContent?.trim());
    expect(options).toEqual(['Todas', 'Mercearia', 'Mercearia › Bebidas']);
    clickOption('Mercearia › Bebidas');
    await settle();

    expect(router.url).toBe('/produtos?categoria=2');
    productsRequest().flush(page([]));
  });

  it('should filter by status', async () => {
    await open();
    await respond([]);

    openSelect('status');
    clickOption('Ativos');
    await settle();

    expect(router.url).toBe('/produtos?situacao=ativos');
    expect(productsRequest().request.params.get('active')).toBe('true');
  });

  it('should let who can manage create, edit, activate and deactivate', async () => {
    await open();
    await respond([coffee, discontinued]);

    const create = element.querySelector('.page-header a');
    expect(create?.textContent?.trim()).toBe('Novo produto');
    expect(create?.getAttribute('href')).toBe('/produtos/novo');
    expect(actionsOf(rowOf('CAF-001'))).toEqual(['Editar', 'Desativar']);
    expect(actionsOf(rowOf('OLD-001'))).toEqual(['Editar', 'Ativar']);
    expect(rowOf('CAF-001').querySelector('.actions a')?.getAttribute('href')).toBe('/produtos/42/editar');
  });

  it('should let the operator only open the detail', async () => {
    await open('/produtos', 'OPERATOR');
    await respond([coffee]);

    expect(element.querySelector('.page-header a')).toBeNull();
    expect(actionsOf(rowOf('CAF-001'))).toEqual([]);
    expect(rowOf('CAF-001').querySelector('a')?.getAttribute('href')).toBe('/produtos/42');
  });

  it('should deactivate and reload the list', async () => {
    await open();
    await respond([coffee]);

    buttonOf(rowOf('CAF-001'), 'Desativar').click();
    const status = backend.expectOne('/api/v1/products/42/status');
    expect(status.request.body).toEqual({ active: false });
    status.flush({ ...coffee, active: false });
    await settle();

    productsRequest().flush(page([{ ...coffee, active: false }]));
    await settle();
    harness.detectChanges();
    expect(actionsOf(rowOf('CAF-001'))).toEqual(['Editar', 'Ativar']);
  });

  it('should explain why a product with stock cannot be deactivated', async () => {
    await open();
    await respond([coffee]);

    buttonOf(rowOf('CAF-001'), 'Desativar').click();
    backend.expectOne('/api/v1/products/42/status').flush(
      {
        type: '/problems/business-rule-violation',
        title: 'Regra de negócio violada',
        status: 422,
        detail: 'Produto com saldo não pode ser desativado',
      },
      { status: 422, statusText: 'Unprocessable Entity' },
    );
    await settle();
    harness.detectChanges();

    expect(element.querySelector('[role="alert"]')?.textContent).toContain('Produto com saldo não pode ser desativado');
  });

  it('should say when no product was found', async () => {
    await open();
    await respond([]);

    expect(element.querySelector('[role="status"]')?.textContent).toContain('Nenhum produto encontrado.');
  });

  it('should offer to try again when the list fails to load', async () => {
    await open();
    productsRequest().error(new ProgressEvent('error'));
    await settle();
    harness.detectChanges();

    expect(element.querySelector('[role="alert"]')?.textContent).toContain('Não foi possível falar com o servidor');
    element.querySelector<HTMLButtonElement>('[role="alert"] button')?.click();
    await settle();

    await respond([coffee]);
    expect(element.querySelector('[role="alert"]')).toBeNull();
  });
});
