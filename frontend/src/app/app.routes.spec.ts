import { TestBed } from '@angular/core/testing';
import { provideRouter, Router, Routes } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { routes } from './app.routes';
import { canOpen, screensOf } from './core/auth/route-access';
import { Session } from './core/auth/session';
import { Role } from './core/format/labels';

// tabela "menu por perfil" de contracts/ui-routes.md, só com as telas já registradas
// cada tarefa que registra uma tela com menu acrescenta a sua linha aqui
const expectedMenu: Record<Role, string[]> = {
  ADMIN: ['Dashboard', 'Estoque', 'Movimentações', 'Produtos', 'Categorias', 'Fornecedores', 'Usuários', 'Auditoria', 'Minha senha'],
  MANAGER: ['Dashboard', 'Estoque', 'Movimentações', 'Produtos', 'Categorias', 'Fornecedores', 'Minha senha'],
  OPERATOR: ['Estoque', 'Movimentações', 'Produtos', 'Minha senha'],
};

function menuOf(role: Role): string[] {
  return screensOf(routes)
    .filter((screen) => screen.menu && canOpen(screen, role))
    .sort((a, b) => (a.menu?.order ?? 0) - (b.menu?.order ?? 0))
    .map((screen) => screen.menu?.label ?? '');
}

describe('app routes', () => {
  it('should give every screen a title for the browser tab', () => {
    const untitled: string[] = [];
    const visit = (list: Routes, parent: string): void => {
      for (const route of list) {
        const url = [parent, route.path].filter(Boolean).join('/');
        // o shell só emoldura as telas filhas, que dão o título
        if (route.loadComponent && !route.children && !route.title) {
          untitled.push(url || '/');
        }
        visit(route.children ?? [], url);
      }
    };

    visit(routes, '');

    expect(untitled).toEqual([]);
  });

  it.each(['ADMIN', 'MANAGER', 'OPERATOR'] as const)('should give %s the menu of the contract', (role) => {
    expect(menuOf(role)).toEqual(expectedMenu[role]);
  });

  describe('navigation', () => {
    let harness: RouterTestingHarness;
    let router: Router;
    let session: Session;

    beforeEach(async () => {
      TestBed.configureTestingModule({ providers: [provideRouter(routes)] });
      harness = await RouterTestingHarness.create();
      router = TestBed.inject(Router);
      session = TestBed.inject(Session);
    });

    it('should send a signed in user from the root to the home screen', async () => {
      session.signIn('token', {
        id: 1,
        name: 'Ana',
        email: 'ana@stockflow.example',
        role: 'OPERATOR',
        active: true,
        createdAt: '',
      });

      await harness.navigateByUrl('/');

      expect(router.url).toBe(session.homeUrl());
    });

    it.each([
      ['ADMIN', '/dashboard'],
      ['MANAGER', '/dashboard'],
      ['OPERATOR', '/estoque'],
    ] as const)('should open the %s on %s', async (role, home) => {
      session.signIn('token', {
        id: 1,
        name: 'Ana',
        email: 'ana@stockflow.example',
        role,
        active: true,
        createdAt: '',
      });

      await harness.navigateByUrl('/');

      expect(router.url).toBe(home);
    });

    it('should keep an operator away from the adjustment typed in the address', async () => {
      session.signIn('token', {
        id: 1,
        name: 'Ana',
        email: 'ana@stockflow.example',
        role: 'OPERATOR',
        active: true,
        createdAt: '',
      });

      await harness.navigateByUrl('/movimentacoes/nova?tipo=ajuste&produto=42');

      expect(router.url).toBe('/acesso-negado');
    });

    it.each([
      '/produtos/novo',
      '/produtos/42/editar',
      '/categorias',
      '/fornecedores',
      '/fornecedores/novo',
      '/fornecedores/15/editar',
    ])(
      'should keep an operator away from the management screen typed in the address (%s)',
      async (url) => {
        session.signIn('token', {
          id: 1,
          name: 'Ana',
          email: 'ana@stockflow.example',
          role: 'OPERATOR',
          active: true,
          createdAt: '',
        });

        await harness.navigateByUrl(url);

        expect(router.url).toBe('/acesso-negado');
      },
    );

    it.each([
      ['MANAGER', '/usuarios'],
      ['MANAGER', '/usuarios/novo'],
      ['MANAGER', '/usuarios/7/editar'],
      ['OPERATOR', '/usuarios'],
      ['MANAGER', '/auditoria'],
      ['OPERATOR', '/auditoria'],
    ] as const)('should keep the %s away from the admin screen typed in the address (%s)', async (role, url) => {
      session.signIn('token', {
        id: 1,
        name: 'Ana',
        email: 'ana@stockflow.example',
        role,
        active: true,
        createdAt: '',
      });

      await harness.navigateByUrl(url);

      expect(router.url).toBe('/acesso-negado');
    });

    it('should show the not found page for an unknown address', async () => {
      session.clear();

      await harness.navigateByUrl('/nao-existe');

      expect(harness.routeNativeElement?.textContent).toContain('Página não encontrada');
    });

    it('should ask for the login before showing the forbidden page', async () => {
      session.clear();

      await harness.navigateByUrl('/acesso-negado');

      expect(router.url).toBe('/login?retorno=%2Facesso-negado');
    });
  });
});
