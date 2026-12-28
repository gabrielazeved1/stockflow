import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { UsersApi } from './users-api';

describe('UsersApi', () => {
  let api: UsersApi;
  let backend: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(UsersApi);
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    backend.verify();
  });

  it('should list users a page at a time', () => {
    api.listUsers({ page: 1, size: 20 }).subscribe();

    const request = backend.expectOne((r) => r.url === '/api/v1/users');
    expect(request.request.method).toBe('GET');
    expect(request.request.params.get('page')).toBe('1');
    expect(request.request.params.get('size')).toBe('20');
  });

  it('should read one user', () => {
    api.getUser(7).subscribe();

    expect(backend.expectOne('/api/v1/users/7').request.method).toBe('GET');
  });

  it('should create a user with the initial password', () => {
    const body = { name: 'Ana Souza', email: 'ana@stockflow.example', role: 'OPERATOR' as const, password: 'senha-forte-123' };

    api.createUser(body).subscribe();

    const request = backend.expectOne('/api/v1/users');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual(body);
  });

  it('should update a user sending the version read', () => {
    const body = { name: 'Ana Souza', email: 'ana@stockflow.example', role: 'MANAGER' as const, version: 2 };

    api.updateUser(7, body).subscribe();

    const request = backend.expectOne('/api/v1/users/7');
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual(body);
  });

  it('should change the status of a user', () => {
    api.changeUserStatus(7, false).subscribe();

    const request = backend.expectOne('/api/v1/users/7/status');
    expect(request.request.method).toBe('PATCH');
    expect(request.request.body).toEqual({ active: false });
  });

  it('should change the own password with the current one', () => {
    api.changeOwnPassword('senha-atual-123', 'senha-nova-456').subscribe();

    const request = backend.expectOne('/api/v1/users/me/password');
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({ currentPassword: 'senha-atual-123', newPassword: 'senha-nova-456' });
  });
});
