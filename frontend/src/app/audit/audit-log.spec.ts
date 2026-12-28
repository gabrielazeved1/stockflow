import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting, TestRequest } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Page } from '../core/http/page';
import { User } from '../users/users-api';
import { AuditLog } from './audit-api';
import { AuditLogPage } from './audit-log';

const productUpdate: AuditLog = {
  id: 310,
  entityType: 'PRODUCT',
  entityId: 42,
  action: 'UPDATED',
  actorId: 1,
  actorName: 'Admin Geral',
  changes: { salePrice: { from: '10.5', to: '12' }, active: { from: true, to: false } },
  occurredAt: '2026-12-26T12:00:00Z',
};
const passwordChange: AuditLog = {
  id: 311,
  entityType: 'USER',
  entityId: 7,
  action: 'UPDATED',
  actorId: 7,
  actorName: 'Ana Souza',
  changes: { password: 'changed' },
  occurredAt: '2026-12-26T13:00:00Z',
};
const supplierCreation: AuditLog = {
  id: 312,
  entityType: 'SUPPLIER',
  entityId: 15,
  action: 'CREATED',
  actorId: 1,
  actorName: 'Admin Geral',
  changes: { legalName: { from: null, to: 'Distribuidora Sul' } },
  occurredAt: '2026-12-26T14:00:00Z',
};
const categoryUpdate: AuditLog = {
  ...productUpdate,
  id: 313,
  entityType: 'CATEGORY',
  entityId: 3,
  changes: { name: { from: 'Bebidas', to: 'Bebidas e sucos' } },
};

const users: User[] = [
  { id: 1, name: 'Admin Geral', email: 'admin@stockflow.example', role: 'ADMIN', active: true, createdAt: '', updatedAt: '', version: 0 },
  { id: 7, name: 'Ana Souza', email: 'ana@stockflow.example', role: 'OPERATOR', active: true, createdAt: '', updatedAt: '', version: 0 },
];

function page<T>(content: T[]): Page<T> {
  return { content, page: 0, size: 20, totalElements: content.length, totalPages: 1 };
}

function settle(): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve));
}

describe('AuditLogPage', () => {
  let harness: RouterTestingHarness;
  let backend: HttpTestingController;
  let router: Router;
  let element: HTMLElement;

  async function open(url = '/auditoria'): Promise<TestRequest> {
    await harness.navigateByUrl(url);
    element = harness.routeNativeElement as HTMLElement;
    backend.expectOne((r) => r.url === '/api/v1/users').flush(page(users));
    return auditRequest();
  }

  function auditRequest(): TestRequest {
    return backend.expectOne((r) => r.url === '/api/v1/audit-logs');
  }

  async function respond(request: TestRequest, records: AuditLog[]): Promise<void> {
    request.flush(page(records));
    await settle();
    harness.detectChanges();
  }

  function rowOf(id: number): HTMLElement {
    const row = element.querySelector<HTMLElement>(`[data-record="${id}"]`);
    if (!row) {
      throw new Error(`registro ${id} não encontrado`);
    }
    return row;
  }

  function choose(name: string, option: string): void {
    element.querySelector<HTMLElement>(`mat-select[name="${name}"]`)?.click();
    harness.detectChanges();
    Array.from(document.querySelectorAll<HTMLElement>('mat-option'))
      .find((candidate) => candidate.textContent?.trim() === option)
      ?.click();
    harness.detectChanges();
  }

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: 'auditoria', component: AuditLogPage }]),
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

  it('should read every filter from the address', async () => {
    const request = await open('/auditoria?entidade=produto&id=42&autor=7&de=2026-12-01&ate=2026-12-31&pagina=2');

    const params = request.request.params;
    expect(params.get('entityType')).toBe('PRODUCT');
    expect(params.get('entityId')).toBe('42');
    expect(params.get('actorId')).toBe('7');
    expect(params.get('from')).toBe('2026-12-01T03:00:00.000Z');
    expect(params.get('to')).toBe('2027-01-01T03:00:00.000Z');
    expect(params.get('page')).toBe('1');
    expect(params.get('size')).toBe('20');
    request.flush(page([]));
  });

  it('should put the chosen entity and author in the address', async () => {
    await respond(await open(), []);

    choose('entityType', 'Fornecedor');
    await settle();
    expect(router.url).toBe('/auditoria?entidade=fornecedor');
    harness.detectChanges();
    auditRequest().flush(page([]));
    await settle();

    choose('actor', 'Ana Souza');
    await settle();
    expect(router.url).toBe('/auditoria?entidade=fornecedor&autor=7');
    harness.detectChanges();
    auditRequest().flush(page([]));
  });

  it('should put the typed entity id in the address', async () => {
    await respond(await open(), []);

    const input = element.querySelector<HTMLInputElement>('input[name="entityId"]');
    if (!input) {
      throw new Error('campo do id não encontrado');
    }
    input.value = '42';
    input.dispatchEvent(new Event('change'));
    await settle();

    expect(router.url).toBe('/auditoria?id=42');
    auditRequest().flush(page([]));
  });

  it('should show date in brasilia, entity with id, action and author', async () => {
    await respond(await open(), [productUpdate]);

    const text = rowOf(310).textContent ?? '';
    expect(element.querySelector('table')?.getAttribute('aria-label')).toBe('Registros da auditoria');
    expect(text).toContain('26/12/2026 09:00');
    expect(text).toContain('Produto #42');
    expect(text).toContain('Alteração');
    expect(text).toContain('Admin Geral');
  });

  it('should show each changed field with from and to side by side', async () => {
    await respond(await open(), [productUpdate, supplierCreation]);

    const changes = Array.from(rowOf(310).querySelectorAll('.change'), (item) => item.textContent?.replace(/\s+/g, ' ').trim());
    expect(changes).toEqual(['Preço de venda de 10.5 para 12', 'Ativo de Sim para Não']);
    expect(rowOf(312).querySelector('.change')?.textContent?.replace(/\s+/g, ' ').trim()).toBe(
      'Razão social de — para Distribuidora Sul',
    );
  });

  it('should show a password change without any value', async () => {
    await respond(await open(), [passwordChange]);

    expect(rowOf(311).querySelector('.change')?.textContent?.trim()).toBe('Senha alterada');
  });

  it('should link each record to its entity', async () => {
    await respond(await open(), [productUpdate, passwordChange, supplierCreation, categoryUpdate]);

    const link = (id: number) => rowOf(id).querySelector('a.entity')?.getAttribute('href');
    expect(link(310)).toBe('/produtos/42');
    expect(link(311)).toBe('/usuarios/7/editar');
    expect(link(312)).toBe('/fornecedores/15/editar');
    expect(link(313)).toBe('/categorias');
  });

  it('should not offer editing or deleting a record', async () => {
    await respond(await open(), [productUpdate]);

    const labels = Array.from(rowOf(310).querySelectorAll('button'), (button) => button.textContent?.trim());
    expect(labels).toEqual([]);
    expect(element.textContent).not.toMatch(/Excluir|Editar registro/);
  });

  it('should say when no record was found', async () => {
    await respond(await open(), []);

    expect(element.querySelector('[role="status"]')?.textContent).toContain('Nenhum registro encontrado.');
  });

  it('should offer to try again when the log fails to load', async () => {
    const request = await open();
    request.error(new ProgressEvent('error'));
    await settle();
    harness.detectChanges();

    expect(element.querySelector('[role="alert"]')?.textContent).toContain('Não foi possível falar com o servidor');
    element.querySelector<HTMLButtonElement>('[role="alert"] button')?.click();
    await settle();
    await respond(auditRequest(), [productUpdate]);
    expect(element.querySelector('[role="alert"]')).toBeNull();
  });
});
