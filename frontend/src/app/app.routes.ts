import { inject } from '@angular/core';
import { Routes } from '@angular/router';
import { Role } from './core/format/labels';
import { roleCanActivate, roleCanMatch } from './core/auth/role.guard';
import { Session } from './core/auth/session';
import { adjustmentGuard } from './inventory/adjustment.guard';

const everyone: Role[] = ['ADMIN', 'MANAGER', 'OPERATOR'];
const managers: Role[] = ['ADMIN', 'MANAGER'];
const admins: Role[] = ['ADMIN'];

// cada tela declara em data os perfis e, se tiver, o item de menu: guarda, menu e tela inicial leem daqui
export const routes: Routes = [
  {
    path: 'login',
    title: 'Entrar',
    loadComponent: () => import('./core/layout/login').then((m) => m.Login),
  },
  {
    path: '',
    loadComponent: () => import('./core/layout/shell').then((m) => m.Shell),
    // sem canMatch aqui: a rota vazia casa como prefixo de qualquer endereço e o /login entraria em laço
    canActivate: [roleCanActivate],
    data: { roles: everyone },
    children: [
      { path: '', pathMatch: 'full', redirectTo: () => inject(Session).homeUrl() },
      {
        path: 'dashboard',
        title: 'Dashboard',
        loadComponent: () => import('./dashboard/dashboard').then((m) => m.DashboardPage),
        canMatch: [roleCanMatch],
        canActivate: [roleCanActivate],
        data: { roles: managers, menu: { label: 'Dashboard', order: 1 } },
      },
      {
        path: 'estoque',
        title: 'Estoque',
        loadComponent: () => import('./inventory/stock-list').then((m) => m.StockList),
        canMatch: [roleCanMatch],
        canActivate: [roleCanActivate],
        data: { roles: everyone, menu: { label: 'Estoque', order: 2 } },
      },
      {
        path: 'movimentacoes',
        title: 'Movimentações',
        loadComponent: () => import('./inventory/movement-history').then((m) => m.MovementHistory),
        canMatch: [roleCanMatch],
        canActivate: [roleCanActivate],
        data: { roles: everyone, menu: { label: 'Movimentações', order: 3 } },
      },
      {
        path: 'movimentacoes/nova',
        title: 'Nova movimentação',
        loadComponent: () => import('./inventory/movement-form').then((m) => m.MovementForm),
        canMatch: [roleCanMatch],
        canActivate: [roleCanActivate, adjustmentGuard],
        // o tipo vem na query string, então a guarda do ajuste roda de novo quando ele muda
        runGuardsAndResolvers: 'paramsOrQueryParamsChange',
        data: { roles: everyone },
      },
      {
        path: 'movimentacoes/:id',
        title: 'Movimentação',
        loadComponent: () => import('./inventory/movement-detail').then((m) => m.MovementDetail),
        canMatch: [roleCanMatch],
        canActivate: [roleCanActivate],
        data: { roles: everyone },
      },
      {
        path: 'produtos',
        title: 'Produtos',
        loadComponent: () => import('./catalog/product-list').then((m) => m.ProductList),
        canMatch: [roleCanMatch],
        canActivate: [roleCanActivate],
        data: { roles: everyone, menu: { label: 'Produtos', order: 4 } },
      },
      {
        path: 'produtos/novo',
        title: 'Novo produto',
        loadComponent: () => import('./catalog/product-form').then((m) => m.ProductForm),
        canMatch: [roleCanMatch],
        canActivate: [roleCanActivate],
        data: { roles: managers },
      },
      {
        path: 'produtos/:id/editar',
        title: 'Editar produto',
        loadComponent: () => import('./catalog/product-form').then((m) => m.ProductForm),
        canMatch: [roleCanMatch],
        canActivate: [roleCanActivate],
        data: { roles: managers },
      },
      {
        path: 'produtos/:id',
        title: 'Produto',
        loadComponent: () => import('./catalog/product-detail').then((m) => m.ProductDetail),
        canMatch: [roleCanMatch],
        canActivate: [roleCanActivate],
        data: { roles: everyone },
      },
      {
        path: 'categorias',
        title: 'Categorias',
        loadComponent: () => import('./catalog/category-tree').then((m) => m.CategoryTree),
        canMatch: [roleCanMatch],
        canActivate: [roleCanActivate],
        data: { roles: managers, menu: { label: 'Categorias', order: 5 } },
      },
      {
        path: 'fornecedores',
        title: 'Fornecedores',
        loadComponent: () => import('./suppliers/supplier-list').then((m) => m.SupplierList),
        canMatch: [roleCanMatch],
        canActivate: [roleCanActivate],
        data: { roles: managers, menu: { label: 'Fornecedores', order: 6 } },
      },
      {
        path: 'fornecedores/novo',
        title: 'Novo fornecedor',
        loadComponent: () => import('./suppliers/supplier-form').then((m) => m.SupplierForm),
        canMatch: [roleCanMatch],
        canActivate: [roleCanActivate],
        data: { roles: managers },
      },
      {
        path: 'fornecedores/:id/editar',
        title: 'Editar fornecedor',
        loadComponent: () => import('./suppliers/supplier-form').then((m) => m.SupplierForm),
        canMatch: [roleCanMatch],
        canActivate: [roleCanActivate],
        data: { roles: managers },
      },
      {
        path: 'usuarios',
        title: 'Usuários',
        loadComponent: () => import('./users/user-list').then((m) => m.UserList),
        canMatch: [roleCanMatch],
        canActivate: [roleCanActivate],
        data: { roles: admins, menu: { label: 'Usuários', order: 7 } },
      },
      {
        path: 'usuarios/novo',
        title: 'Novo usuário',
        loadComponent: () => import('./users/user-form').then((m) => m.UserForm),
        canMatch: [roleCanMatch],
        canActivate: [roleCanActivate],
        data: { roles: admins },
      },
      {
        path: 'usuarios/:id/editar',
        title: 'Editar usuário',
        loadComponent: () => import('./users/user-form').then((m) => m.UserForm),
        canMatch: [roleCanMatch],
        canActivate: [roleCanActivate],
        data: { roles: admins },
      },
      {
        path: 'auditoria',
        title: 'Auditoria',
        loadComponent: () => import('./audit/audit-log').then((m) => m.AuditLogPage),
        canMatch: [roleCanMatch],
        canActivate: [roleCanActivate],
        data: { roles: admins, menu: { label: 'Auditoria', order: 8 } },
      },
      {
        path: 'minha-senha',
        title: 'Minha senha',
        loadComponent: () => import('./users/change-password').then((m) => m.ChangePassword),
        canMatch: [roleCanMatch],
        canActivate: [roleCanActivate],
        data: { roles: everyone, menu: { label: 'Minha senha', order: 9 } },
      },
      {
        path: 'acesso-negado',
        title: 'Acesso negado',
        loadComponent: () => import('./core/layout/forbidden').then((m) => m.Forbidden),
      },
    ],
  },
  {
    path: '**',
    title: 'Página não encontrada',
    loadComponent: () => import('./core/layout/not-found').then((m) => m.NotFound),
  },
];
