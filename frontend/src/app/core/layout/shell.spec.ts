import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router, Routes } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Role } from '../format/labels';
import { authInterceptor } from '../auth/auth.interceptor';
import { CurrentUser, LOGOUT_URL } from '../auth/auth-api';
import { onLogoutElsewhere } from '../auth/cross-tab';
import { Session } from '../auth/session';
import { Shell } from './shell';

@Component({ template: '' })
class Blank {}

const managers: Role[] = ['ADMIN', 'MANAGER'];
const everyone: Role[] = ['ADMIN', 'MANAGER', 'OPERATOR'];

// fora de ordem de propósito: o menu segue menu.order, não a ordem da configuração
const routes: Routes = [
  {
    path: '',
    component: Shell,
    children: [
      { path: 'usuarios', component: Blank, data: { roles: ['ADMIN'], menu: { label: 'Usuários', order: 9 } } },
      { path: 'estoque', component: Blank, data: { roles: everyone, menu: { label: 'Estoque', order: 2 } } },
      { path: 'produtos/:id', component: Blank, data: { roles: everyone } },
      { path: 'dashboard', component: Blank, data: { roles: managers, menu: { label: 'Dashboard', order: 1 } } },
      {
        path: 'movimentacoes',
        component: Blank,
        data: { roles: everyone, menu: { label: 'Movimentações', order: 3 } },
      },
    ],
  },
];

function userWith(role: Role): CurrentUser {
  return {
    id: 1,
    name: 'Ana Souza',
    email: 'ana@stockflow.example',
    role,
    active: true,
    createdAt: '2026-12-26T12:00:00Z',
  };
}

describe('Shell', () => {
  let fixture: ComponentFixture<Shell>;
  let session: Session;

  function renderAs(role: Role): HTMLElement {
    session.signIn('token', userWith(role));
    fixture = TestBed.createComponent(Shell);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  function menuOf(element: HTMLElement): string[] {
    return Array.from(element.querySelectorAll('nav a'), (link) => link.textContent?.trim() ?? '');
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter(routes),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    session = TestBed.inject(Session);
  });

  it.each([
    ['ADMIN', ['Dashboard', 'Estoque', 'Movimentações', 'Usuários']],
    ['MANAGER', ['Dashboard', 'Estoque', 'Movimentações']],
    ['OPERATOR', ['Estoque', 'Movimentações']],
  ] as const)('should build the menu of %s from the registered routes', (role, expected) => {
    expect(menuOf(renderAs(role))).toEqual(expected);
  });

  it('should link each menu item to its screen', () => {
    const links = renderAs('OPERATOR').querySelectorAll('nav a');

    expect(Array.from(links, (link) => link.getAttribute('href'))).toEqual(['/estoque', '/movimentacoes']);
  });

  it('should show the name and the role of the user', () => {
    const toolbar = renderAs('MANAGER').querySelector('mat-toolbar')?.textContent ?? '';

    expect(toolbar).toContain('Ana Souza');
    expect(toolbar).toContain('Gerente');
  });

  it('should log out, tell the other tabs and go to the login even when the server is unreachable', async () => {
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const otherTab = new Promise<void>((resolve) => {
      const stop = onLogoutElsewhere(() => {
        stop();
        resolve();
      });
    });
    const element = renderAs('OPERATOR');
    const logout = Array.from(element.querySelectorAll('button')).find(
      (button) => button.textContent?.trim() === 'Sair',
    );

    logout?.click();
    const request = TestBed.inject(HttpTestingController).expectOne(LOGOUT_URL);
    expect(request.request.method).toBe('POST');
    expect(request.request.headers.get('Authorization')).toBe('Bearer token');
    request.error(new ProgressEvent('error'));

    await expect(otherTab).resolves.toBeUndefined();
    expect(session.status()).toBe('anonymous');
    expect(navigate).toHaveBeenCalledWith(['/login']);
  });
});

@Component({ template: '<h1>Estoque</h1><input name="q" />' })
class StockScreen {}

@Component({ template: '<h1>Movimentações</h1>' })
class MovementsScreen {}

describe('Shell keyboard navigation', () => {
  let harness: RouterTestingHarness;
  let router: Router;

  function settle(): Promise<void> {
    return new Promise((resolve) => setTimeout(resolve));
  }

  function heading(): HTMLElement | null {
    return harness.routeNativeElement?.ownerDocument.querySelector('main h1') ?? null;
  }

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          {
            path: '',
            component: Shell,
            children: [
              { path: 'estoque', component: StockScreen, data: { roles: everyone, menu: { label: 'Estoque', order: 1 } } },
              { path: 'movimentacoes', component: MovementsScreen, data: { roles: everyone } },
            ],
          },
        ]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    TestBed.inject(Session).signIn('token', userWith('OPERATOR'));
    harness = await RouterTestingHarness.create();
    router = TestBed.inject(Router);
    await harness.navigateByUrl('/estoque');
  });

  it('should offer a first link that skips the menu and focuses the content', () => {
    const page = harness.fixture.nativeElement as HTMLElement;
    const skip = page.querySelector<HTMLAnchorElement>('a.skip-link');

    expect(skip?.textContent?.trim()).toBe('Pular para o conteúdo');
    expect(page.querySelector('a')).toBe(skip);
    skip?.click();
    expect(document.activeElement).toBe(page.querySelector('main'));
  });

  it('should move the focus to the heading of the new screen', async () => {
    await harness.navigateByUrl('/movimentacoes');
    await settle();

    expect(document.activeElement).toBe(heading());
    expect(heading()?.textContent).toBe('Movimentações');
  });

  it('should keep the focus where it is when only the filters of the screen change', async () => {
    const search = (harness.fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>('input[name="q"]');
    search?.focus();

    await router.navigateByUrl('/estoque?q=cafe');
    await settle();

    expect(document.activeElement).toBe(search);
  });
});
