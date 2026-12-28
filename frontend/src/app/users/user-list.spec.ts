import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting, TestRequest } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { HarnessLoader } from '@angular/cdk/testing';
import { TestbedHarnessEnvironment } from '@angular/cdk/testing/testbed';
import { MatTableHarness } from '@angular/material/table/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Session } from '../core/auth/session';
import { Page } from '../core/http/page';
import { User } from './users-api';
import { UserList } from './user-list';

const me: User = {
  id: 1,
  name: 'Admin Geral',
  email: 'admin@stockflow.example',
  role: 'ADMIN',
  active: true,
  createdAt: '',
  updatedAt: '',
  version: 0,
};
const ana: User = { ...me, id: 7, name: 'Ana Souza', email: 'ana@stockflow.example', role: 'OPERATOR' };
const bruno: User = { ...me, id: 8, name: 'Bruno Lima', email: 'bruno@stockflow.example', role: 'MANAGER', active: false };

function page(content: User[], totalElements = content.length): Page<User> {
  return { content, page: 0, size: 20, totalElements, totalPages: Math.ceil(totalElements / 20) };
}

function settle(): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve));
}

describe('UserList', () => {
  let harness: RouterTestingHarness;
  let backend: HttpTestingController;
  let loader: HarnessLoader;
  let element: HTMLElement;

  async function open(url = '/usuarios'): Promise<void> {
    TestBed.inject(Session).signIn('token', { ...me, createdAt: '' });
    await harness.navigateByUrl(url);
    element = harness.routeNativeElement as HTMLElement;
    loader = TestbedHarnessEnvironment.loader(harness.fixture);
  }

  function usersRequest(): TestRequest {
    return backend.expectOne((r) => r.url === '/api/v1/users' && r.method === 'GET');
  }

  async function respond(content: User[], totalElements?: number): Promise<void> {
    usersRequest().flush(page(content, totalElements));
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

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: 'usuarios', component: UserList }]),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    });
    harness = await RouterTestingHarness.create();
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    backend.verify();
  });

  it('should show name, e-mail, role and status of each user', async () => {
    await open();
    await respond([me, ana, bruno]);

    const cells = await (await loader.getHarness(MatTableHarness)).getCellTextByColumnName();

    expect(cells['name'].text).toEqual(['Admin Geral', 'Ana Souza', 'Bruno Lima']);
    expect(element.querySelector('table')?.getAttribute('aria-label')).toBe('Usuários');
    expect(cells['email'].text).toEqual(['admin@stockflow.example', 'ana@stockflow.example', 'bruno@stockflow.example']);
    expect(cells['role'].text).toEqual(['Administrador', 'Operador', 'Gerente']);
    expect(cells['status'].text).toEqual(['Ativo', 'Ativo', 'Inativo']);
  });

  it('should read the page from the address', async () => {
    await open('/usuarios?pagina=2');

    const request = usersRequest();
    expect(request.request.params.get('page')).toBe('1');
    expect(request.request.params.get('size')).toBe('20');
    request.flush(page([]));
  });

  it('should offer creating, editing and changing the status of the others', async () => {
    await open();
    await respond([me, ana, bruno]);

    const create = element.querySelector('.page-header a');
    expect(create?.textContent?.trim()).toBe('Novo usuário');
    expect(create?.getAttribute('href')).toBe('/usuarios/novo');
    expect(actionsOf(rowOf('Ana Souza'))).toEqual(['Editar', 'Desativar']);
    expect(actionsOf(rowOf('Bruno Lima'))).toEqual(['Editar', 'Ativar']);
    expect(rowOf('Ana Souza').querySelector('.actions a')?.getAttribute('href')).toBe('/usuarios/7/editar');
  });

  it('should not offer changing the status of the signed in user', async () => {
    await open();
    await respond([me, ana]);

    expect(actionsOf(rowOf('Admin Geral'))).toEqual(['Editar']);
    expect(rowOf('Admin Geral').textContent).toContain('Você');
  });

  it('should deactivate a user and reload the list', async () => {
    await open();
    await respond([me, ana]);

    Array.from(rowOf('Ana Souza').querySelectorAll<HTMLButtonElement>('button'))
      .find((button) => button.textContent?.trim() === 'Desativar')
      ?.click();
    const status = backend.expectOne('/api/v1/users/7/status');
    expect(status.request.body).toEqual({ active: false });
    status.flush({ ...ana, active: false });
    await settle();

    await respond([me, { ...ana, active: false }]);
    expect(actionsOf(rowOf('Ana Souza'))).toEqual(['Editar', 'Ativar']);
  });

  it('should explain why the last admin cannot be deactivated', async () => {
    const other: User = { ...me, id: 9, name: 'Outra Admin' };
    await open();
    await respond([me, other]);

    Array.from(rowOf('Outra Admin').querySelectorAll<HTMLButtonElement>('button'))
      .find((button) => button.textContent?.trim() === 'Desativar')
      ?.click();
    backend.expectOne('/api/v1/users/9/status').flush(
      { type: '/problems/business-rule-violation', title: 'Regra', status: 422, detail: 'Precisa haver ao menos um ADMIN ativo' },
      { status: 422, statusText: 'Unprocessable Entity' },
    );
    await settle();
    harness.detectChanges();

    expect(element.querySelector('[role="alert"]')?.textContent).toContain('Precisa haver ao menos um ADMIN ativo');
  });

  it('should say when no user was found', async () => {
    await open();
    await respond([]);

    expect(element.querySelector('[role="status"]')?.textContent).toContain('Nenhum usuário encontrado.');
  });

  it('should offer to try again when the list fails to load', async () => {
    await open();
    usersRequest().error(new ProgressEvent('error'));
    await settle();
    harness.detectChanges();

    expect(element.querySelector('[role="alert"]')?.textContent).toContain('Não foi possível falar com o servidor');
    element.querySelector<HTMLButtonElement>('[role="alert"] button')?.click();
    await settle();
    await respond([me]);
    expect(element.querySelector('[role="alert"]')).toBeNull();
  });
});
