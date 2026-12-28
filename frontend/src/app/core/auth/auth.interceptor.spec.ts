import { HttpClient, HttpErrorResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { authInterceptor } from './auth.interceptor';
import { CurrentUser, LOGIN_URL, ME_URL, REFRESH_URL } from './auth-api';
import { Session } from './session';

const PRODUCTS = '/api/v1/products';
const OUTBOUND = '/api/v1/stock-movements/outbound';

const operator: CurrentUser = {
  id: 7,
  name: 'Ana Souza',
  email: 'ana@stockflow.example',
  role: 'OPERATOR',
  active: true,
  createdAt: '2026-12-26T12:00:00Z',
};

const unauthorized = { status: 401, statusText: 'Unauthorized' };

function settle(): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve));
}

describe('authInterceptor', () => {
  let http: HttpClient;
  let backend: HttpTestingController;
  let session: Session;
  let router: Router;
  let lockRequest: ReturnType<typeof vi.fn>;

  beforeEach(() => {
    lockRequest = vi.fn((_name: string, callback: () => Promise<unknown>) => callback());
    Object.defineProperty(navigator, 'locks', { value: { request: lockRequest }, configurable: true });

    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        provideRouter([]),
      ],
    });
    http = TestBed.inject(HttpClient);
    backend = TestBed.inject(HttpTestingController);
    session = TestBed.inject(Session);
    router = TestBed.inject(Router);
    session.signIn('token-velho', operator);
  });

  afterEach(() => {
    backend.verify();
    Reflect.deleteProperty(navigator, 'locks');
  });

  it('should send the access token to the api, except to login and refresh', () => {
    http.get(PRODUCTS).subscribe();
    http.post(LOGIN_URL, {}).subscribe();
    http.post(REFRESH_URL, null).subscribe();

    expect(backend.expectOne(PRODUCTS).request.headers.get('Authorization')).toBe('Bearer token-velho');
    expect(backend.expectOne(LOGIN_URL).request.headers.has('Authorization')).toBe(false);
    expect(backend.expectOne(REFRESH_URL).request.headers.has('Authorization')).toBe(false);
  });

  it('should refresh once for parallel 401s and repeat each request with the same headers', async () => {
    const results = [
      firstValueFrom(http.get(PRODUCTS, { params: { page: '0' } })),
      firstValueFrom(http.get(PRODUCTS, { params: { page: '1' } })),
      firstValueFrom(
        http.post(OUTBOUND, { quantity: 1 }, { headers: { 'Idempotency-Key': 'chave-da-intencao' } }),
      ),
    ];
    backend.expectOne(`${PRODUCTS}?page=0`).flush(null, unauthorized);
    backend.expectOne(`${PRODUCTS}?page=1`).flush(null, unauthorized);
    backend.expectOne(OUTBOUND).flush(null, unauthorized);
    await settle();

    backend.expectOne(REFRESH_URL).flush({ accessToken: 'token-novo', tokenType: 'Bearer', expiresIn: 900 });
    await settle();

    const retries = [
      backend.expectOne(`${PRODUCTS}?page=0`),
      backend.expectOne(`${PRODUCTS}?page=1`),
      backend.expectOne(OUTBOUND),
    ];
    for (const retry of retries) {
      expect(retry.request.headers.get('Authorization')).toBe('Bearer token-novo');
    }
    expect(retries[2].request.headers.get('Idempotency-Key')).toBe('chave-da-intencao');
    expect(retries[2].request.body).toEqual({ quantity: 1 });
    retries.forEach((retry, index) => retry.flush({ index }));

    await expect(Promise.all(results)).resolves.toEqual([{ index: 0 }, { index: 1 }, { index: 2 }]);
    expect(lockRequest).toHaveBeenCalledTimes(1);
    expect(session.accessToken()).toBe('token-novo');
  });

  it('should repeat with the current token when the 401 came from a token already replaced', async () => {
    const result = firstValueFrom(http.get(PRODUCTS));
    const stale = backend.expectOne(PRODUCTS);
    session.updateToken('token-novo');
    stale.flush(null, unauthorized);
    await settle();

    const retry = backend.expectOne(PRODUCTS);
    expect(retry.request.headers.get('Authorization')).toBe('Bearer token-novo');
    retry.flush([]);

    await expect(result).resolves.toEqual([]);
    expect(lockRequest).not.toHaveBeenCalled();
  });

  it('should end the session once and go to the login when the refresh is refused', async () => {
    vi.spyOn(router, 'url', 'get').mockReturnValue('/movimentacoes?pagina=2');
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    const results = [firstValueFrom(http.get(PRODUCTS)), firstValueFrom(http.get(OUTBOUND))].map((call) =>
      call.catch((error: HttpErrorResponse) => error.status),
    );
    backend.expectOne(PRODUCTS).flush(null, unauthorized);
    backend.expectOne(OUTBOUND).flush(null, unauthorized);
    await settle();

    backend.expectOne(REFRESH_URL).flush(null, unauthorized);

    await expect(Promise.all(results)).resolves.toEqual([401, 401]);
    expect(session.status()).toBe('anonymous');
    expect(session.accessToken()).toBeNull();
    expect(navigate).toHaveBeenCalledTimes(1);
    expect(navigate).toHaveBeenCalledWith(['/login'], {
      queryParams: { retorno: '/movimentacoes?pagina=2', sessao: 'expirada' },
    });
  });

  it('should keep the session when the refresh cannot reach the server', async () => {
    const navigate = vi.spyOn(router, 'navigate');
    const result = firstValueFrom(http.get(PRODUCTS)).catch((error: HttpErrorResponse) => error.status);
    backend.expectOne(PRODUCTS).flush(null, unauthorized);
    await settle();

    backend.expectOne(REFRESH_URL).error(new ProgressEvent('error'));

    await expect(result).resolves.toBe(0);
    expect(session.status()).toBe('authenticated');
    expect(navigate).not.toHaveBeenCalled();
  });

  it('should not loop when the refresh endpoint itself answers 401', async () => {
    const result = firstValueFrom(http.post(REFRESH_URL, null)).catch(
      (error: HttpErrorResponse) => error.status,
    );

    backend.expectOne(REFRESH_URL).flush(null, unauthorized);

    await expect(result).resolves.toBe(401);
  });

  it('should reload the current user on 403 and still report the error', async () => {
    const result = firstValueFrom(http.get(PRODUCTS)).catch((error: HttpErrorResponse) => error.status);

    backend.expectOne(PRODUCTS).flush(null, { status: 403, statusText: 'Forbidden' });
    const me = backend.expectOne(ME_URL);
    expect(me.request.headers.get('Authorization')).toBe('Bearer token-velho');
    me.flush({ ...operator, role: 'MANAGER' });

    await expect(result).resolves.toBe(403);
    expect(session.role()).toBe('MANAGER');
  });

  it('should not reload the user again when /users/me itself answers 403', async () => {
    const result = firstValueFrom(http.get(ME_URL)).catch((error: HttpErrorResponse) => error.status);

    backend.expectOne(ME_URL).flush(null, { status: 403, statusText: 'Forbidden' });

    await expect(result).resolves.toBe(403);
  });
});
