import { TestBed } from '@angular/core/testing';
import { provideRouter, Routes } from '@angular/router';
import { Role } from '../format/labels';
import { CurrentUser } from './auth-api';
import { Session } from './session';

class Blank {}

const managers: Role[] = ['ADMIN', 'MANAGER'];
const everyone: Role[] = ['ADMIN', 'MANAGER', 'OPERATOR'];

const withDashboard: Routes = [
  {
    path: '',
    children: [
      { path: 'dashboard', component: Blank, data: { roles: managers } },
      { path: 'estoque', component: Blank, data: { roles: everyone } },
    ],
  },
];

const withoutDashboard: Routes = [
  { path: '', children: [{ path: 'estoque', component: Blank, data: { roles: everyone } }] },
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

function sessionWith(routes: Routes): Session {
  TestBed.configureTestingModule({ providers: [provideRouter(routes)] });
  return TestBed.inject(Session);
}

describe('Session', () => {
  it('should start restoring, without token or user', () => {
    const session = sessionWith([]);

    expect(session.status()).toBe('restoring');
    expect(session.accessToken()).toBeNull();
    expect(session.user()).toBeNull();
  });

  it('should become authenticated on sign in and anonymous on clear', () => {
    const session = sessionWith([]);

    session.signIn('token-1', userWith('OPERATOR'));
    expect(session.status()).toBe('authenticated');
    expect(session.accessToken()).toBe('token-1');
    expect(session.role()).toBe('OPERATOR');

    session.clear();
    expect(session.status()).toBe('anonymous');
    expect(session.accessToken()).toBeNull();
    expect(session.user()).toBeNull();
  });

  it('should replace the token and the user without leaving the session', () => {
    const session = sessionWith([]);
    session.signIn('token-1', userWith('OPERATOR'));

    session.updateToken('token-2');
    session.updateUser(userWith('MANAGER'));

    expect(session.accessToken()).toBe('token-2');
    expect(session.role()).toBe('MANAGER');
    expect(session.status()).toBe('authenticated');
  });

  it.each([
    ['ADMIN', withDashboard, '/dashboard'],
    ['MANAGER', withDashboard, '/dashboard'],
    ['OPERATOR', withDashboard, '/estoque'],
    ['ADMIN', withoutDashboard, '/estoque'],
    ['MANAGER', withoutDashboard, '/estoque'],
    ['OPERATOR', withoutDashboard, '/estoque'],
  ] as const)('should send %s to the first registered screen it can open', (role, routes, home) => {
    const session = sessionWith(routes);

    session.signIn('token', userWith(role));

    expect(session.homeUrl()).toBe(home);
  });

  it('should send to the forbidden screen when no home screen is registered for the role', () => {
    const session = sessionWith([]);

    session.signIn('token', userWith('OPERATOR'));

    expect(session.homeUrl()).toBe('/acesso-negado');
  });

  it('should send anyone without a session to the login', () => {
    const session = sessionWith(withDashboard);

    session.clear();

    expect(session.homeUrl()).toBe('/login');
  });

  it.each([
    ['ADMIN', true, true],
    ['MANAGER', true, false],
    ['OPERATOR', false, false],
  ] as const)('should derive the permissions of %s', (role, canManage, isAdmin) => {
    const session = sessionWith([]);

    session.signIn('token', userWith(role));

    expect(session.canManage()).toBe(canManage);
    expect(session.isAdmin()).toBe(isAdmin);
  });

  it.each(['/estoque', '/movimentacoes?pagina=2'])('should remember the internal path %s', (url) => {
    const session = sessionWith([]);

    session.rememberReturn(url);

    expect(session.returnUrl()).toBe(url);
  });

  it.each(['https://evil.example', '//evil.example', 'estoque', 'javascript:alert(1)', '/\\evil.example'])(
    'should refuse %s as return address',
    (url) => {
      const session = sessionWith([]);

      session.rememberReturn(url);

      expect(session.returnUrl()).toBeNull();
    },
  );

  it('should never write the token to web storage', () => {
    const setItem = vi.spyOn(Storage.prototype, 'setItem');
    const session = sessionWith(withDashboard);

    session.signIn('token-1', userWith('ADMIN'));
    session.updateToken('token-2');
    session.clear();

    expect(setItem).not.toHaveBeenCalled();
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);
    setItem.mockRestore();
  });
});
