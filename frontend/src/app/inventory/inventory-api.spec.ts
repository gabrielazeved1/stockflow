import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { InventoryApi, Movement } from './inventory-api';

const movement = { id: 1001, productId: 42, type: 'OUTBOUND' } as Movement;

describe('InventoryApi', () => {
  let api: InventoryApi;
  let backend: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(InventoryApi);
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    backend.verify();
    vi.useRealTimers();
  });

  it('should list balances sending only the filters given', () => {
    api.listBalances({ q: 'café', belowMinimum: true, page: 2, size: 20 }).subscribe();
    api.listBalances({ page: 0, size: 20 }).subscribe();

    const filtered = backend.expectOne((request) => request.url === '/api/v1/inventory' && request.params.has('q'));
    expect(filtered.request.params.get('q')).toBe('café');
    expect(filtered.request.params.get('belowMinimum')).toBe('true');
    expect(filtered.request.params.get('page')).toBe('2');
    expect(filtered.request.params.get('size')).toBe('20');
    const plain = backend.expectOne((request) => request.url === '/api/v1/inventory' && !request.params.has('q'));
    expect(plain.request.params.keys()).toEqual(['page', 'size']);
  });

  it('should read the balance of one product', () => {
    api.getBalance(42).subscribe();

    backend.expectOne('/api/v1/inventory/42');
  });

  it('should list movements with every filter of the history', () => {
    api
      .listMovements({
        productId: 42,
        type: 'OUTBOUND',
        reason: 'SALE',
        userId: 7,
        from: '2026-12-01T03:00:00.000Z',
        to: '2027-01-01T03:00:00.000Z',
        page: 0,
        size: 20,
      })
      .subscribe();

    const request = backend.expectOne((r) => r.url === '/api/v1/stock-movements');
    expect(Object.fromEntries(request.request.params.keys().map((key) => [key, request.request.params.get(key)]))).toEqual({
      productId: '42',
      type: 'OUTBOUND',
      reason: 'SALE',
      userId: '7',
      from: '2026-12-01T03:00:00.000Z',
      to: '2027-01-01T03:00:00.000Z',
      page: '0',
      size: '20',
    });
  });

  it('should read one movement', () => {
    api.getMovement(1001).subscribe();

    backend.expectOne('/api/v1/stock-movements/1001');
  });

  it.each([
    ['INBOUND', '/api/v1/stock-movements/inbound'],
    ['OUTBOUND', '/api/v1/stock-movements/outbound'],
    ['ADJUSTMENT', '/api/v1/stock-movements/adjustments'],
  ] as const)('should record %s with the key of the intention', async (type, url) => {
    const body = { productId: 42, quantity: 1, reason: 'SALE' };
    const result = firstValueFrom(api.record(type, body, 'chave-1'));

    const request = backend.expectOne(url);
    expect(request.request.method).toBe('POST');
    expect(request.request.headers.get('Idempotency-Key')).toBe('chave-1');
    expect(request.request.body).toEqual(body);
    request.flush(movement, { status: 201, statusText: 'Created' });

    await expect(result).resolves.toEqual({ movement, replayed: false });
  });

  it('should tell when the server replayed the original movement', async () => {
    const result = firstValueFrom(api.record('OUTBOUND', {}, 'chave-1'));

    backend
      .expectOne('/api/v1/stock-movements/outbound')
      .flush(movement, { status: 200, statusText: 'OK', headers: { 'Idempotent-Replayed': 'true' } });

    await expect(result).resolves.toEqual({ movement, replayed: true });
  });

  it('should give up after 15 seconds as an unknown outcome', async () => {
    vi.useFakeTimers();
    const result = firstValueFrom(api.record('OUTBOUND', {}, 'chave-1')).catch((error: unknown) => error);
    const request = backend.expectOne('/api/v1/stock-movements/outbound');

    await vi.advanceTimersByTimeAsync(15_000);

    const error = await result;
    expect(error).toBeInstanceOf(HttpErrorResponse);
    expect((error as HttpErrorResponse).status).toBe(0);
    expect(request.cancelled).toBe(true);
  });
});
