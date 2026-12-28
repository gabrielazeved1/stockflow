import { inject } from '@angular/core';
import { toObservable } from '@angular/core/rxjs-interop';
import { CanActivateFn, CanMatchFn, Data, Router, UrlSegment, UrlTree } from '@angular/router';
import { filter, map, Observable, take } from 'rxjs';
import { Role } from '../format/labels';
import { ScreenData } from './route-access';
import { Session } from './session';

// esconder a tela é só conveniência: a autorização de verdade é do backend
export const roleCanMatch: CanMatchFn = (route, segments) => {
  const router = inject(Router);
  const navigation = router.currentNavigation();
  const url = navigation ? router.serializeUrl(navigation.initialUrl) : pathOf(segments);
  return decide(route.data, url);
};

export const roleCanActivate: CanActivateFn = (route, state) => decide(route.data, state.url);

function decide(data: Data | undefined, url: string): Observable<boolean | UrlTree> {
  const session = inject(Session);
  const router = inject(Router);
  const roles: Role[] = (data as ScreenData | undefined)?.roles ?? [];

  return toObservable(session.status).pipe(
    filter((status) => status !== 'restoring'),
    take(1),
    map(() => {
      const role = session.role();
      if (session.status() === 'anonymous' || !role) {
        return router.createUrlTree(['/login'], { queryParams: { retorno: url } });
      }
      return roles.includes(role) || router.createUrlTree(['/acesso-negado']);
    }),
  );
}

function pathOf(segments: UrlSegment[]): string {
  return `/${segments.map((segment) => segment.path).join('/')}`;
}
