import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting, TestRequest } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Session } from '../core/auth/session';
import { User } from './users-api';
import { UserForm } from './user-form';

@Component({ template: '' })
class Blank {}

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
const ana: User = { ...me, id: 7, name: 'Ana Souza', email: 'ana@stockflow.example', role: 'OPERATOR', version: 2 };

function problem(status: number, type: string, detail: string) {
  return [
    { type, title: 'Erro', status, detail },
    { status, statusText: 'Erro' },
  ] as const;
}

function settle(): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve));
}

describe('UserForm', () => {
  let harness: RouterTestingHarness;
  let backend: HttpTestingController;
  let router: Router;
  let element: HTMLElement;

  async function open(url: string): Promise<void> {
    TestBed.inject(Session).signIn('token', { ...me, createdAt: '' });
    await harness.navigateByUrl(url);
    element = harness.routeNativeElement as HTMLElement;
    harness.detectChanges();
  }

  async function openEdit(user: User = ana): Promise<void> {
    await open(`/usuarios/${user.id}/editar`);
    backend.expectOne(`/api/v1/users/${user.id}`).flush(user);
    await settle();
    harness.detectChanges();
  }

  function field(name: string): HTMLInputElement {
    const input = element.querySelector<HTMLInputElement>(`[name="${name}"]`);
    if (!input) {
      throw new Error(`campo ${name} não encontrado`);
    }
    return input;
  }

  function type(name: string, value: string): void {
    const input = field(name);
    input.value = value;
    input.dispatchEvent(new Event('input'));
    input.dispatchEvent(new Event('blur'));
    harness.detectChanges();
  }

  function choose(name: string, option: string): void {
    element.querySelector<HTMLElement>(`mat-select[name="${name}"]`)?.click();
    harness.detectChanges();
    Array.from(document.querySelectorAll<HTMLElement>('mat-option'))
      .find((candidate) => candidate.textContent?.trim() === option)
      ?.click();
    harness.detectChanges();
  }

  function button(label: string): HTMLButtonElement {
    const found = Array.from(element.querySelectorAll<HTMLButtonElement>('button')).find(
      (candidate) => candidate.textContent?.trim() === label,
    );
    if (!found) {
      throw new Error(`botão ${label} não encontrado`);
    }
    return found;
  }

  function save(): void {
    button('Salvar').click();
    harness.detectChanges();
  }

  function createRequest(): TestRequest {
    return backend.expectOne((r) => r.url === '/api/v1/users' && r.method === 'POST');
  }

  function fillNewUser(): void {
    type('name', ' Ana Souza ');
    type('email', 'ana@stockflow.example');
    choose('role', 'Operador');
    type('password', 'senha-forte-123');
  }

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'usuarios/novo', component: UserForm },
          { path: 'usuarios/:id/editar', component: UserForm },
          { path: 'usuarios', component: Blank },
        ]),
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

  describe('creation', () => {
    it('should create the user with the initial password and go back to the list', async () => {
      await open('/usuarios/novo');
      fillNewUser();

      save();

      const request = createRequest();
      expect(request.request.body).toEqual({
        name: 'Ana Souza',
        email: 'ana@stockflow.example',
        role: 'OPERATOR',
        password: 'senha-forte-123',
      });
      request.flush(ana);
      await settle();
      expect(router.url).toBe('/usuarios');
    });

    it('should ask for every field before sending', async () => {
      await open('/usuarios/novo');

      save();

      const text = element.textContent ?? '';
      expect(text).toContain('Informe o nome');
      expect(text).toContain('Informe o e-mail');
      expect(text).toContain('Escolha o perfil');
      expect(text).toContain('Informe a senha inicial');
    });

    it('should check e-mail, sizes and the password rule', async () => {
      await open('/usuarios/novo');

      type('email', 'ana@');
      expect(element.textContent).toContain('E-mail inválido');
      type('name', 'x'.repeat(121));
      expect(element.textContent).toContain('No máximo 120 caracteres');
      type('password', 'curta');
      expect(element.textContent).toContain('A senha precisa de pelo menos 10 caracteres e no máximo 72 bytes');
      type('password', 'ç'.repeat(37));
      expect(element.textContent).toContain('A senha precisa de pelo menos 10 caracteres e no máximo 72 bytes');
    });

    it('should put a repeated e-mail on the e-mail field', async () => {
      await open('/usuarios/novo');
      fillNewUser();
      save();

      createRequest().flush(...problem(409, '/problems/duplicate-resource', 'Já existe um usuário com este e-mail'));
      await settle();
      harness.detectChanges();

      expect(element.querySelector('mat-error')?.textContent).toContain('E-mail já cadastrado');
    });

    it('should keep the save button disabled while sending', async () => {
      await open('/usuarios/novo');
      fillNewUser();

      save();

      expect(button('Salvar').disabled).toBe(true);
      createRequest().error(new ProgressEvent('error'));
      await settle();
      harness.detectChanges();
      expect(button('Salvar').disabled).toBe(false);
      expect(element.querySelector('[role="alert"]')?.textContent).toContain('Não foi possível falar com o servidor');
    });
  });

  describe('edition', () => {
    it('should fill name, e-mail and role, without the password field', async () => {
      await openEdit();

      expect(field('name').value).toBe('Ana Souza');
      expect(field('email').value).toBe('ana@stockflow.example');
      expect(element.querySelector('mat-select[name="role"]')?.textContent).toContain('Operador');
      expect(element.querySelector('[name="password"]')).toBeNull();
    });

    it('should send the changes with the version read', async () => {
      await openEdit();
      choose('role', 'Gerente');

      save();

      const request = backend.expectOne((r) => r.url === '/api/v1/users/7' && r.method === 'PUT');
      expect(request.request.body).toEqual({
        name: 'Ana Souza',
        email: 'ana@stockflow.example',
        role: 'MANAGER',
        version: 2,
      });
      request.flush({ ...ana, role: 'MANAGER', version: 3 });
      await settle();
      expect(router.url).toBe('/usuarios');
    });

    it('should not let the signed in user change the own role', async () => {
      await openEdit(me);

      expect(element.querySelector('mat-select[name="role"]')?.getAttribute('aria-disabled')).toBe('true');
      expect(element.textContent).toContain('Você não pode mudar o próprio perfil');
    });

    it('should show why the role of the last admin cannot change', async () => {
      await openEdit({ ...ana, role: 'ADMIN' });
      choose('role', 'Gerente');
      save();

      backend
        .expectOne((r) => r.url === '/api/v1/users/7' && r.method === 'PUT')
        .flush(...problem(422, '/problems/business-rule-violation', 'Precisa haver ao menos um ADMIN ativo'));
      await settle();
      harness.detectChanges();

      expect(element.querySelector('[role="alert"]')?.textContent).toContain('Precisa haver ao menos um ADMIN ativo');
    });

    it('should warn about a change made by someone else and reload the current data', async () => {
      await openEdit();
      type('name', 'Ana S.');
      save();
      backend
        .expectOne((r) => r.url === '/api/v1/users/7' && r.method === 'PUT')
        .flush(...problem(409, '/problems/concurrent-modification', 'Versão desatualizada'));
      await settle();
      harness.detectChanges();

      expect(element.querySelector('[role="alert"]')?.textContent).toContain(
        'Este usuário foi alterado por outra pessoa',
      );
      button('Recarregar dados atuais').click();
      backend.expectOne('/api/v1/users/7').flush({ ...ana, name: 'Ana Souza Lima', version: 4 });
      await settle();
      harness.detectChanges();

      expect(field('name').value).toBe('Ana Souza Lima');
      save();
      expect(
        backend.expectOne((r) => r.url === '/api/v1/users/7' && r.method === 'PUT').request.body.version,
      ).toBe(4);
    });
  });
});
