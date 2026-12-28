import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting, TestRequest } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { CatalogApi, Category } from './catalog-api';

const drinks: Category = { id: 2, name: 'Bebidas', parentId: 1, active: true, version: 0, children: null };
const grocery: Category = { id: 1, name: 'Mercearia', parentId: null, active: true, version: 0, children: [drinks] };
const cleaning: Category = { id: 3, name: 'Limpeza', parentId: null, active: false, version: 1, children: [] };

function paramsOf(request: TestRequest): Record<string, string | null> {
  const params = request.request.params;
  return Object.fromEntries(params.keys().map((key) => [key, params.get(key)]));
}

describe('CatalogApi', () => {
  let api: CatalogApi;
  let backend: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(CatalogApi);
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    backend.verify();
  });

  it('should list products sending only the filters given', () => {
    api.listProducts({ q: 'café', categoryId: 3, active: false, page: 1, size: 20 }).subscribe();

    const request = backend.expectOne((r) => r.url === '/api/v1/products');
    expect(request.request.method).toBe('GET');
    expect(paramsOf(request)).toEqual({ q: 'café', categoryId: '3', active: 'false', page: '1', size: '20' });
  });

  it('should read one product', () => {
    api.getProduct(42).subscribe();

    expect(backend.expectOne('/api/v1/products/42').request.method).toBe('GET');
  });

  it('should create a product with the whole body', () => {
    const body = {
      sku: 'CAF-001',
      name: 'Café em grãos',
      unit: 'KG' as const,
      minQuantity: 5,
      description: null,
      categoryId: 3,
      costPrice: 40.5,
      salePrice: 65.9,
    };

    api.createProduct(body).subscribe();

    const request = backend.expectOne('/api/v1/products');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual(body);
  });

  it('should update a product sending the version read', () => {
    const body = {
      name: 'Café em grãos especial',
      description: 'Torra média',
      categoryId: 3,
      costPrice: 41,
      salePrice: 66,
      minQuantity: 5,
      version: 3,
    };

    api.updateProduct(42, body).subscribe();

    const request = backend.expectOne('/api/v1/products/42');
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual(body);
  });

  it('should change the status of a product', () => {
    api.changeProductStatus(42, false).subscribe();

    const request = backend.expectOne('/api/v1/products/42/status');
    expect(request.request.method).toBe('PATCH');
    expect(request.request.body).toEqual({ active: false });
  });

  it('should list categories with the filters given', () => {
    api.listCategories({ active: true, page: 0, size: 100 }).subscribe();

    const request = backend.expectOne((r) => r.url === '/api/v1/categories');
    expect(request.request.method).toBe('GET');
    expect(paramsOf(request)).toEqual({ active: 'true', page: '0', size: '100' });
  });

  it('should read every page of the category tree, a hundred at a time', () => {
    let roots: Category[] | undefined;
    api.listCategoryTree().subscribe((value) => (roots = value));

    const first = backend.expectOne((r) => r.url === '/api/v1/categories' && r.params.get('page') === '0');
    expect(paramsOf(first)).toEqual({ page: '0', size: '100' });
    first.flush({ content: [grocery], page: 0, size: 100, totalElements: 101, totalPages: 2 });
    const second = backend.expectOne((r) => r.url === '/api/v1/categories' && r.params.get('page') === '1');
    second.flush({ content: [cleaning], page: 1, size: 100, totalElements: 101, totalPages: 2 });

    expect(roots).toEqual([grocery, cleaning]);
  });

  it('should create, update and change the status of a category', () => {
    api.createCategory({ name: 'Bebidas', parentId: 1 }).subscribe();
    api.updateCategory(3, { name: 'Bebidas frias', parentId: 1, version: 2 }).subscribe();
    api.changeCategoryStatus(3, true).subscribe();

    const created = backend.expectOne((r) => r.url === '/api/v1/categories' && r.method === 'POST');
    expect(created.request.body).toEqual({ name: 'Bebidas', parentId: 1 });
    const updated = backend.expectOne('/api/v1/categories/3');
    expect(updated.request.method).toBe('PUT');
    expect(updated.request.body).toEqual({ name: 'Bebidas frias', parentId: 1, version: 2 });
    const status = backend.expectOne('/api/v1/categories/3/status');
    expect(status.request.method).toBe('PATCH');
    expect(status.request.body).toEqual({ active: true });
  });
});
