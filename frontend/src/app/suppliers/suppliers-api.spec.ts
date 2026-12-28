import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { SupplierBody, SuppliersApi } from './suppliers-api';

const body: SupplierBody = {
  legalName: 'Distribuidora Boa Safra Ltda',
  contactName: 'Carlos Lima',
  cnpj: '11222333000181',
  email: 'contato@boasafra.example',
  phone: '(41) 3000-0000',
  address: {
    street: 'Rua das Flores',
    number: '120',
    complement: null,
    district: 'Centro',
    city: 'Curitiba',
    state: 'PR',
    zipCode: '80010000',
  },
};

describe('SuppliersApi', () => {
  let api: SuppliersApi;
  let backend: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(SuppliersApi);
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    backend.verify();
  });

  it('should list suppliers sending only the filters given', () => {
    api.listSuppliers({ q: 'safra', active: true, page: 2, size: 20 }).subscribe();
    api.listSuppliers({ page: 0, size: 20 }).subscribe();

    const filtered = backend.expectOne((r) => r.url === '/api/v1/suppliers' && r.params.has('q'));
    expect(filtered.request.method).toBe('GET');
    expect(filtered.request.params.get('q')).toBe('safra');
    expect(filtered.request.params.get('active')).toBe('true');
    expect(filtered.request.params.get('page')).toBe('2');
    const plain = backend.expectOne((r) => r.url === '/api/v1/suppliers' && !r.params.has('q'));
    expect(plain.request.params.keys()).toEqual(['page', 'size']);
  });

  it('should read one supplier', () => {
    api.getSupplier(15).subscribe();

    expect(backend.expectOne('/api/v1/suppliers/15').request.method).toBe('GET');
  });

  it('should create a supplier with the whole body', () => {
    api.createSupplier(body).subscribe();

    const request = backend.expectOne('/api/v1/suppliers');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual(body);
  });

  it('should update a supplier sending the version read', () => {
    api.updateSupplier(15, { ...body, version: 4 }).subscribe();

    const request = backend.expectOne('/api/v1/suppliers/15');
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({ ...body, version: 4 });
  });

  it('should change the status of a supplier', () => {
    api.changeSupplierStatus(15, false).subscribe();

    const request = backend.expectOne('/api/v1/suppliers/15/status');
    expect(request.request.method).toBe('PATCH');
    expect(request.request.body).toEqual({ active: false });
  });
});
