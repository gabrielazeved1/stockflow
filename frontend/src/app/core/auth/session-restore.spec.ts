import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { authInterceptor } from './auth.interceptor';
import { CurrentUser, ME_URL, REFRESH_URL } from './auth-api';
import { announceLogout, onLogoutElsewhere } from './cross-tab';
import { Session } from './session';
import { restoreSession } from './session-restore';

const manager: CurrentUser = {
  id: 3,
  name: 'Bruno Lima',
  email: 'bruno@stockflow.example',
  role: 'MANAGER',
  active: true,
  createdAt: '2026-12-26T12:00:00Z',
};

function settle(): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve));
}

describe('restoreSession', () => {
  let backend: HttpTestingController;
  let session: Session;
  let restoring: Promise<void>;

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        provideRouter([]),
      ],
    });
    backend = TestBed.inject(HttpTestingController);
    session = TestBed.inject(Session);
    restoring = TestBed.runInInjectionContext(() => restoreSession());
    await settle();
  });

  afterEach(() => {
    backend.verify();
  });

  it('should restore the session from the refresh cookie and the current user', async () => {
    backend.expectOne(REFRESH_URL).flush({ accessToken: 'token-1', tokenType: 'Bearer', expiresIn: 900 });
    await settle();
    const me = backend.expectOne(ME_URL);
    expect(me.request.headers.get('Authorization')).toBe('Bearer token-1');
    me.flush(manager);

    await restoring;
    expect(session.status()).toBe('authenticated');
    expect(session.user()).toEqual(manager);
    expect(session.accessToken()).toBe('token-1');
  });

  it('should open anonymous when there is no valid cookie', async () => {
    backend.expectOne(REFRESH_URL).flush(null, { status: 401, statusText: 'Unauthorized' });

    await restoring;
    expect(session.status()).toBe('anonymous');
  });

  it('should open anonymous without breaking when the server is unreachable', async () => {
    backend.expectOne(REFRESH_URL).error(new ProgressEvent('error'));

    await expect(restoring).resolves.toBeUndefined();
    expect(session.status()).toBe('anonymous');
  });

  it('should open anonymous when the current user cannot be read', async () => {
    backend.expectOne(REFRESH_URL).flush({ accessToken: 'token-1', tokenType: 'Bearer', expiresIn: 900 });
    await settle();
    backend.expectOne(ME_URL).flush(null, { status: 500, statusText: 'Server Error' });

    await restoring;
    expect(session.status()).toBe('anonymous');
    expect(session.accessToken()).toBeNull();
  });

  it('should end the session and go to the login when another tab logs out', async () => {
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    backend.expectOne(REFRESH_URL).flush({ accessToken: 'token-1', tokenType: 'Bearer', expiresIn: 900 });
    await settle();
    backend.expectOne(ME_URL).flush(manager);
    await restoring;

    announceLogout();
    await vi.waitFor(() => expect(session.status()).toBe('anonymous'));

    expect(navigate).toHaveBeenCalledWith(['/login']);
  });

  // o aviso também chega aos outros ouvintes desta aba, e navegar de novo apagaria o aviso da troca de senha no login
  it('should ignore the announcement when this tab already ended its session', async () => {
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    backend.expectOne(REFRESH_URL).flush({ accessToken: 'token-1', tokenType: 'Bearer', expiresIn: 900 });
    await settle();
    backend.expectOne(ME_URL).flush(manager);
    await restoring;
    const delivered = new Promise<void>((resolve) => {
      const stop = onLogoutElsewhere(() => {
        stop();
        resolve();
      });
    });

    announceLogout();
    session.clear();
    await delivered;
    await settle();

    expect(navigate).not.toHaveBeenCalled();
  });
});
