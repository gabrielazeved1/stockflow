import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting, TestRequest } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { HarnessLoader } from '@angular/cdk/testing';
import { TestbedHarnessEnvironment } from '@angular/cdk/testing/testbed';
import { MatTableHarness } from '@angular/material/table/testing';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Page } from '../core/http/page';
import { Supplier } from './suppliers-api';
import { SupplierList } from './supplier-list';

const harvest: Supplier = {
  id: 15,
  legalName: 'Distribuidora Boa Safra Ltda',
  contactName: 'Carlos Lima',
  cnpj: '11222333000181',
  email: 'contato@boasafra.example',
  phone: '(41) 3000-0000',
  address: null,
  active: true,
  version: 4,
};

const closed: Supplier = { ...harvest, id: 16, legalName: 'Atacado Antigo Ltda', cnpj: null, contactName: null, active: false };

function page(content: Supplier[]): Page<Supplier> {
  return { content, page: 0, size: 20, totalElements: content.length, totalPages: 1 };
}

function settle(): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve));
}

describe('SupplierList', () => {
  let harness: RouterTestingHarness;
  let backend: HttpTestingController;
  let router: Router;
  let loader: HarnessLoader;
  let element: HTMLElement;

  async function open(url = '/fornecedores'): Promise<void> {
    await harness.navigateByUrl(url);
    element = harness.routeNativeElement as HTMLElement;
    loader = TestbedHarnessEnvironment.loader(harness.fixture);
  }

  function suppliersRequest(): TestRequest {
    return backend.expectOne((r) => r.url === '/api/v1/suppliers' && r.method === 'GET');
  }

  async function respond(content: Supplier[]): Promise<void> {
    suppliersRequest().flush(page(content));
    await settle();
    harness.detectChanges();
  }

  function rowOf(name: string): HTMLElement {
    const row = Array.from(element.querySelectorAll<HTMLElement>('tr[mat-row]')).find((tr) =>
      tr.textContent?.includes(name),
    );
    if (!row) {
      throw new Error(`linha ${name} não encontrada`);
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

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: 'fornecedores', component: SupplierList }]),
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

  it('should show legal name, formatted cnpj, contact and status', async () => {
    await open();
    await respond([harvest, closed]);

    const cells = await (await loader.getHarness(MatTableHarness)).getCellTextByColumnName();

    expect(cells['legalName'].text).toEqual(['Distribuidora Boa Safra Ltda', 'Atacado Antigo Ltda']);
    expect(element.querySelector('table')?.getAttribute('aria-label')).toBe('Fornecedores');
    expect(cells['cnpj'].text).toEqual(['11.222.333/0001-81', '—']);
    expect(cells['contact'].text).toEqual(['Carlos Lima · (41) 3000-0000', '(41) 3000-0000']);
    expect(cells['status'].text).toEqual(['Ativo', 'Inativo']);
  });

  it('should read the search, the status and the page from the address', async () => {
    await open('/fornecedores?q=safra&situacao=inativos&pagina=2');

    const request = suppliersRequest();
    expect(request.request.params.get('q')).toBe('safra');
    expect(request.request.params.get('active')).toBe('false');
    expect(request.request.params.get('page')).toBe('1');
    request.flush(page([]));
  });

  it('should search by legal name and go back to the first page', async () => {
    await open('/fornecedores?pagina=3');
    await respond([]);

    const input = element.querySelector<HTMLInputElement>('input[name="q"]');
    if (!input) {
      throw new Error('busca não encontrada');
    }
    input.value = 'safra';
    input.dispatchEvent(new Event('input'));
    input.form?.dispatchEvent(new Event('submit'));
    await settle();

    expect(router.url).toBe('/fornecedores?q=safra');
    suppliersRequest().flush(page([]));
  });

  it('should filter by status', async () => {
    await open();
    await respond([]);

    element.querySelector<HTMLElement>('mat-select[name="status"]')?.click();
    harness.detectChanges();
    Array.from(document.querySelectorAll<HTMLElement>('mat-option'))
      .find((option) => option.textContent?.trim() === 'Ativos')
      ?.click();
    await settle();

    expect(router.url).toBe('/fornecedores?situacao=ativos');
    expect(suppliersRequest().request.params.get('active')).toBe('true');
  });

  it('should offer creating, editing, activating and deactivating', async () => {
    await open();
    await respond([harvest, closed]);

    const create = element.querySelector('.page-header a');
    expect(create?.textContent?.trim()).toBe('Novo fornecedor');
    expect(create?.getAttribute('href')).toBe('/fornecedores/novo');
    expect(actionsOf(rowOf('Boa Safra'))).toEqual(['Editar', 'Desativar']);
    expect(actionsOf(rowOf('Atacado Antigo'))).toEqual(['Editar', 'Ativar']);
    expect(rowOf('Boa Safra').querySelector('.actions a')?.getAttribute('href')).toBe('/fornecedores/15/editar');
  });

  it('should deactivate and reload the list', async () => {
    await open();
    await respond([harvest]);

    buttonOf(rowOf('Boa Safra'), 'Desativar').click();
    const status = backend.expectOne('/api/v1/suppliers/15/status');
    expect(status.request.body).toEqual({ active: false });
    status.flush({ ...harvest, active: false });
    await settle();

    await respond([{ ...harvest, active: false }]);
    expect(actionsOf(rowOf('Boa Safra'))).toEqual(['Editar', 'Ativar']);
  });

  it('should show why the status could not change', async () => {
    await open();
    await respond([harvest]);

    buttonOf(rowOf('Boa Safra'), 'Desativar').click();
    backend.expectOne('/api/v1/suppliers/15/status').flush(
      { type: '/problems/not-found', title: 'Não encontrado', status: 404, detail: 'Fornecedor 15 não encontrado' },
      { status: 404, statusText: 'Not Found' },
    );
    await settle();
    harness.detectChanges();

    expect(element.querySelector('[role="alert"]')?.textContent).toContain('Fornecedor 15 não encontrado');
  });

  it('should say when no supplier was found', async () => {
    await open();
    await respond([]);

    expect(element.querySelector('[role="status"]')?.textContent).toContain('Nenhum fornecedor encontrado.');
  });

  it('should offer to try again when the list fails to load', async () => {
    await open();
    suppliersRequest().error(new ProgressEvent('error'));
    await settle();
    harness.detectChanges();

    expect(element.querySelector('[role="alert"]')?.textContent).toContain('Não foi possível falar com o servidor');
    element.querySelector<HTMLButtonElement>('[role="alert"] button')?.click();
    await settle();

    await respond([harvest]);
    expect(element.querySelector('[role="alert"]')).toBeNull();
  });
});
