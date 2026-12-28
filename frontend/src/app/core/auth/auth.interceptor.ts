import { HttpErrorResponse, HttpInterceptorFn, HttpRequest } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Router } from '@angular/router';
import {
  catchError,
  defer,
  finalize,
  firstValueFrom,
  map,
  Observable,
  of,
  shareReplay,
  switchMap,
  tap,
  throwError,
} from 'rxjs';
import { AuthApi, LOGIN_URL, ME_URL, REFRESH_URL } from './auth-api';
import { withRefreshLock } from './cross-tab';
import { Session } from './session';

const PUBLIC_URLS = [LOGIN_URL, REFRESH_URL];

export const authInterceptor: HttpInterceptorFn = (request, next) => {
  if (PUBLIC_URLS.includes(request.url)) {
    return next(request);
  }
  const session = inject(Session);
  const renewal = inject(SessionRenewal);
  const sentToken = session.accessToken();

  return next(withToken(request, sentToken)).pipe(
    catchError((error: unknown) => {
      if (!(error instanceof HttpErrorResponse)) {
        return throwError(() => error);
      }
      if (error.status === 401 && sentToken) {
        const current = session.accessToken();
        // outra requisição já renovou enquanto esta estava no ar: basta repetir com o token atual
        const token$ = current && current !== sentToken ? of(current) : renewal.renew(error);
        // a repetição usa a mesma requisição, então mantém corpo e cabeçalhos, inclusive o Idempotency-Key
        return token$.pipe(switchMap((token) => next(withToken(request, token))));
      }
      if (error.status === 403 && request.url !== ME_URL) {
        return renewal.reloadUser().pipe(switchMap(() => throwError(() => error)));
      }
      return throwError(() => error);
    }),
  );
};

@Injectable({ providedIn: 'root' })
export class SessionRenewal {
  private readonly authApi = inject(AuthApi);
  private readonly session = inject(Session);
  private readonly router = inject(Router);
  private inFlight: Observable<string> | null = null;

  // várias requisições com 401 ao mesmo tempo esperam a mesma renovação
  renew(original: HttpErrorResponse): Observable<string> {
    this.inFlight ??= defer(() => withRefreshLock(() => firstValueFrom(this.authApi.refresh()))).pipe(
      map((response) => response.accessToken),
      tap((token) => this.session.updateToken(token)),
      catchError((error: unknown) => {
        if (isRefused(error)) {
          this.expire();
        }
        return throwError(() => error);
      }),
      finalize(() => {
        this.inFlight = null;
      }),
      shareReplay({ bufferSize: 1, refCount: false }),
    );
    return this.inFlight.pipe(
      catchError((error: unknown) => throwError(() => (isRefused(error) ? original : error))),
    );
  }

  // depois de um 403 o perfil pode ter mudado: relê para o menu e as guardas refletirem o atual
  reloadUser(): Observable<void> {
    return this.authApi.me().pipe(
      tap((user) => this.session.updateUser(user)),
      map(() => undefined),
      // a falha ao reler o perfil não pode esconder o 403 original, que segue para a tela
      catchError(() => of(undefined)),
    );
  }

  private expire(): void {
    const retorno = this.router.url;
    this.session.clear();
    void this.router.navigate(['/login'], { queryParams: { retorno, sessao: 'expirada' } });
  }
}

function withToken(request: HttpRequest<unknown>, token: string | null): HttpRequest<unknown> {
  return token ? request.clone({ setHeaders: { Authorization: `Bearer ${token}` } }) : request;
}

// recusa definitiva do servidor; sem rede ou 5xx a sessão continua, porque o cookie pode ainda valer
function isRefused(error: unknown): boolean {
  return error instanceof HttpErrorResponse && error.status >= 400 && error.status < 500;
}
