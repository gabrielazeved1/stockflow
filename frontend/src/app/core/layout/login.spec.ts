import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { authInterceptor } from '../auth/auth.interceptor';
import { CurrentUser, LOGIN_URL, ME_URL } from '../auth/auth-api';
import { Session } from '../auth/session';
import { Login } from './login';

@Component({ template: '' })
class Blank {}

const operator: CurrentUser = {
  id: 7,
  name: 'Ana Souza',
  email: 'ana@stockflow.example',
  role: 'OPERATOR',
  active: true,
  createdAt: '2026-12-26T12:00:00Z',
};

function settle(): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve));
}

describe('Login', () => {
  let harness: RouterTestingHarness;
  let backend: HttpTestingController;
  let session: Session;
  let navigateByUrl: ReturnType<typeof vi.spyOn>;

  async function open(url = '/login'): Promise<HTMLElement> {
    await harness.navigateByUrl(url);
    navigateByUrl = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    return harness.routeNativeElement as HTMLElement;
  }

  function type(element: HTMLElement, name: string, value: string): void {
    const input = element.querySelector<HTMLInputElement>(`input[name="${name}"]`);
    if (!input) {
      throw new Error(`campo ${name} não encontrado`);
    }
    input.value = value;
    input.dispatchEvent(new Event('input'));
  }

  function submit(element: HTMLElement): HTMLButtonElement {
    const button = element.querySelector<HTMLButtonElement>('button[type="submit"]');
    if (!button) {
      throw new Error('botão Entrar não encontrado');
    }
    button.click();
    harness.detectChanges();
    return button;
  }

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'login', component: Login },
          { path: '', children: [{ path: 'estoque', component: Blank, data: { roles: ['OPERATOR'] } }] },
        ]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    harness = await RouterTestingHarness.create();
    backend = TestBed.inject(HttpTestingController);
    session = TestBed.inject(Session);
    session.clear();
  });

  afterEach(() => {
    backend.verify();
  });

  it('should require a valid e-mail and the password before sending', async () => {
    const element = await open();

    submit(element);
    expect(element.textContent).toContain('Informe o e-mail');
    expect(element.textContent).toContain('Informe a senha');

    type(element, 'email', 'ana');
    submit(element);
    expect(element.textContent).toContain('E-mail inválido');
    backend.expectNone(LOGIN_URL);
  });

  it('should sign in, read the user and go to the home screen', async () => {
    const element = await open();
    type(element, 'email', 'ana@stockflow.example');
    type(element, 'password', 'segredo-forte');

    const button = submit(element);
    expect(button.disabled).toBe(true);
    const login = backend.expectOne(LOGIN_URL);
    expect(login.request.body).toEqual({ email: 'ana@stockflow.example', password: 'segredo-forte' });
    login.flush({ accessToken: 'token-1', tokenType: 'Bearer', expiresIn: 900 });
    await settle();
    const me = backend.expectOne(ME_URL);
    expect(me.request.headers.get('Authorization')).toBe('Bearer token-1');
    me.flush(operator);
    await settle();

    expect(session.status()).toBe('authenticated');
    expect(navigateByUrl).toHaveBeenCalledWith('/estoque');
  });

  it('should go back to the remembered screen after signing in', async () => {
    const element = await open('/login?retorno=%2Fmovimentacoes%3Fpagina%3D2');
    type(element, 'email', 'ana@stockflow.example');
    type(element, 'password', 'segredo-forte');

    submit(element);
    backend.expectOne(LOGIN_URL).flush({ accessToken: 'token-1', tokenType: 'Bearer', expiresIn: 900 });
    await settle();
    backend.expectOne(ME_URL).flush(operator);
    await settle();

    expect(navigateByUrl).toHaveBeenCalledWith('/movimentacoes?pagina=2');
  });

  it('should ignore a return address outside the application', async () => {
    const element = await open('/login?retorno=https%3A%2F%2Fevil.example');
    type(element, 'email', 'ana@stockflow.example');
    type(element, 'password', 'segredo-forte');

    submit(element);
    backend.expectOne(LOGIN_URL).flush({ accessToken: 'token-1', tokenType: 'Bearer', expiresIn: 900 });
    await settle();
    backend.expectOne(ME_URL).flush(operator);
    await settle();

    expect(navigateByUrl).toHaveBeenCalledWith('/estoque');
  });

  it('should show one message for wrong credentials and keep the e-mail', async () => {
    const element = await open();
    type(element, 'email', 'ana@stockflow.example');
    type(element, 'password', 'errada');

    const button = submit(element);
    backend.expectOne(LOGIN_URL).flush(
      { type: '/problems/unauthorized', title: 'Não autenticado', status: 401, detail: 'Credenciais inválidas' },
      { status: 401, statusText: 'Unauthorized' },
    );
    await settle();
    harness.detectChanges();

    expect(element.querySelector('[role="alert"]')?.textContent).toContain('Credenciais inválidas.');
    expect(element.querySelector<HTMLInputElement>('input[name="email"]')?.value).toBe('ana@stockflow.example');
    expect(button.disabled).toBe(false);
    expect(session.status()).toBe('anonymous');
  });

  it('should show the message of the server for other failures', async () => {
    const element = await open();
    type(element, 'email', 'ana@stockflow.example');
    type(element, 'password', 'segredo-forte');

    submit(element);
    backend.expectOne(LOGIN_URL).error(new ProgressEvent('error'));
    await settle();
    harness.detectChanges();

    expect(element.querySelector('[role="alert"]')?.textContent).toContain(
      'Não foi possível falar com o servidor',
    );
  });

  it('should explain that the session ended', async () => {
    const element = await open('/login?sessao=expirada');

    expect(element.textContent).toContain('Sua sessão terminou. Entre de novo para continuar.');
  });

  it('should confirm that the password changed', async () => {
    const element = await open('/login?senha=alterada');

    expect(element.querySelector('[role="status"]')?.textContent).toContain('Senha alterada. Entre com a nova senha.');
  });

  it('should send a signed in user straight to the home screen', async () => {
    session.signIn('token', operator);
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl');

    await harness.navigateByUrl('/login');

    expect(navigate).toHaveBeenCalledWith('/estoque', { replaceUrl: true });
  });
});
