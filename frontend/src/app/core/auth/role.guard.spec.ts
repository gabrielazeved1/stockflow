import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router, Routes } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Role } from '../format/labels';
import { CurrentUser } from './auth-api';
import { roleCanActivate, roleCanMatch } from './role.guard';
import { Session } from './session';

@Component({ template: '' })
class Blank {}

const guarded = (path: string, roles: Role[]) => ({
  path,
  component: Blank,
  canMatch: [roleCanMatch],
  canActivate: [roleCanActivate],
  data: { roles },
});

const routes: Routes = [
  { path: 'login', component: Blank },
  { path: 'acesso-negado', component: Blank },
  guarded('estoque', ['ADMIN', 'MANAGER', 'OPERATOR']),
  guarded('usuarios', ['ADMIN']),
];

function userWith(role: Role): CurrentUser {
  return { id: 1, name: 'Ana', email: 'ana@stockflow.example', role, active: true, createdAt: '' };
}

describe('role guard', () => {
  let harness: RouterTestingHarness;
  let router: Router;
  let session: Session;

  beforeEach(async () => {
    TestBed.configureTestingModule({ providers: [provideRouter(routes)] });
    harness = await RouterTestingHarness.create();
    router = TestBed.inject(Router);
    session = TestBed.inject(Session);
  });

  it('should wait for the session to be restored before deciding', async () => {
    const navigation = harness.navigateByUrl('/estoque');
    await new Promise((resolve) => setTimeout(resolve, 20));
    expect(router.url).not.toBe('/estoque');

    session.signIn('token', userWith('OPERATOR'));
    await navigation;

    expect(router.url).toBe('/estoque');
  });

  it('should send anyone without a session to the login, remembering where they were going', async () => {
    session.clear();

    await harness.navigateByUrl('/usuarios?pagina=2');

    expect(router.url).toBe('/login?retorno=%2Fusuarios%3Fpagina%3D2');
  });

  it('should send a role outside the list to the forbidden screen', async () => {
    session.signIn('token', userWith('MANAGER'));

    await harness.navigateByUrl('/usuarios');

    expect(router.url).toBe('/acesso-negado');
  });

  it('should let an allowed role in', async () => {
    session.signIn('token', userWith('ADMIN'));

    await harness.navigateByUrl('/usuarios');

    expect(router.url).toBe('/usuarios');
  });

  it('should re-check on activation after the role changes', async () => {
    session.signIn('token', userWith('ADMIN'));
    await harness.navigateByUrl('/usuarios');

    session.updateUser(userWith('OPERATOR'));
    await harness.navigateByUrl('/usuarios?pagina=2');

    expect(router.url).toBe('/acesso-negado');
  });
});
