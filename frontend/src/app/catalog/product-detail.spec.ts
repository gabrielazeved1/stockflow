import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { CurrentUser } from '../core/auth/auth-api';
import { Session } from '../core/auth/session';
import { Role } from '../core/format/labels';
import { Balance } from '../inventory/inventory-api';
import { Category, Product } from './catalog-api';
import { ProductDetail } from './product-detail';

const coffee: Product = {
  id: 42,
  sku: 'CAF-001',
  name: 'Café em grãos',
  unit: 'KG',
  minQuantity: 5,
  description: 'Torra média, saco de 1 kg',
  categoryId: 2,
  costPrice: 40.5,
  salePrice: 65.9,
  active: true,
  version: 3,
};

const balance: Balance = {
  productId: 42,
  sku: 'CAF-001',
  name: 'Café em grãos',
  unit: 'KG',
  quantity: 2.5,
  minQuantity: 5,
  belowMinimum: true,
  active: true,
  updatedAt: '2026-12-26T12:00:00Z',
};

const drinks: Category = { id: 2, name: 'Bebidas', parentId: 1, active: true, version: 0, children: null };
const grocery: Category = { id: 1, name: 'Mercearia', parentId: null, active: true, version: 0, children: [drinks] };

function userWith(role: Role): CurrentUser {
  return { id: 7, name: 'Ana', email: 'ana@stockflow.example', role, active: true, createdAt: '' };
}

function settle(): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve));
}

describe('ProductDetail', () => {
  let harness: RouterTestingHarness;
  let backend: HttpTestingController;
  let element: HTMLElement;

  async function open(role: Role, product: Product = coffee): Promise<void> {
    TestBed.inject(Session).signIn('token', userWith(role));
    await harness.navigateByUrl(`/produtos/${product.id}`);
    element = harness.routeNativeElement as HTMLElement;
    backend.expectOne(`/api/v1/products/${product.id}`).flush(product);
    backend.expectOne(`/api/v1/inventory/${product.id}`).flush(balance);
    backend.expectOne((r) => r.url === '/api/v1/categories').flush({
      content: [grocery],
      page: 0,
      size: 100,
      totalElements: 1,
      totalPages: 1,
    });
    await settle();
    harness.detectChanges();
  }

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: 'produtos/:id', component: ProductDetail }]),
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

  it('should show the product with category, prices and current balance', async () => {
    await open('OPERATOR');

    const text = element.textContent ?? '';
    for (const expected of [
      'CAF-001 · Café em grãos',
      'KG',
      'Mercearia › Bebidas',
      'R$\u00a040,50',
      'R$\u00a065,90',
      '5 KG',
      '2,5 KG',
      'Estoque baixo',
      'Torra média, saco de 1 kg',
      'Ativo',
    ]) {
      expect(text).toContain(expected);
    }
  });

  it('should show prices not given as a dash', async () => {
    await open('OPERATOR', { ...coffee, costPrice: null, salePrice: null, description: null });

    expect(element.querySelectorAll('dd')[3]?.textContent?.trim()).toBe('—');
    expect(element.textContent).not.toContain('Descrição');
  });

  it('should not offer editing to the operator', async () => {
    await open('OPERATOR');

    expect(element.textContent).not.toContain('Editar');
  });

  it('should offer editing to who can manage', async () => {
    await open('MANAGER');

    const edit = Array.from(element.querySelectorAll('a')).find((link) => link.textContent?.trim() === 'Editar');
    expect(edit?.getAttribute('href')).toBe('/produtos/42/editar');
  });

  it('should say when the product does not exist', async () => {
    TestBed.inject(Session).signIn('token', userWith('OPERATOR'));
    await harness.navigateByUrl('/produtos/999');
    element = harness.routeNativeElement as HTMLElement;
    const notFound = { type: '/problems/not-found', title: 'Não encontrado', status: 404, detail: 'Produto 999 não encontrado' };
    backend.expectOne('/api/v1/products/999').flush(notFound, { status: 404, statusText: 'Not Found' });
    backend.expectOne('/api/v1/inventory/999').flush(notFound, { status: 404, statusText: 'Not Found' });
    backend.expectOne((r) => r.url === '/api/v1/categories').flush({
      content: [],
      page: 0,
      size: 100,
      totalElements: 0,
      totalPages: 0,
    });
    await settle();
    harness.detectChanges();

    expect(element.textContent).toContain('Produto não encontrado.');
  });
});
