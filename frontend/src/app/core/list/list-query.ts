import { computed, inject, Signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, ParamMap, Params, Router } from '@angular/router';

const PAGE_PARAM = 'pagina';

export interface ListQuery {
  readonly params: Signal<ParamMap>;
  // na tela a página começa em 1, na api em 0
  readonly pageIndex: Signal<number>;
  text(name: string): Signal<string>;
  filter(changes: Params): void;
  goToPage(index: number): void;
}

// filtros e página das listas ficam no endereço, para recarregar, voltar e o atalho do painel mostrarem a mesma lista
// precisa rodar num contexto de injeção, como o inicializador de um campo de componente
export function listQuery(): ListQuery {
  const route = inject(ActivatedRoute);
  const router = inject(Router);
  const params = toSignal(route.queryParamMap, { requireSync: true });

  const navigate = (changes: Params): void => {
    void router.navigate([], { relativeTo: route, queryParams: changes, queryParamsHandling: 'merge' });
  };

  return {
    params,
    pageIndex: computed(() => Math.max(0, (Number(params().get(PAGE_PARAM)) || 1) - 1)),
    text: (name) => computed(() => params().get(name) ?? ''),
    filter: (changes) => navigate({ ...emptyToNull(changes), [PAGE_PARAM]: null }),
    goToPage: (index) => navigate({ [PAGE_PARAM]: index > 0 ? index + 1 : null }),
  };
}

function emptyToNull(changes: Params): Params {
  return Object.fromEntries(Object.entries(changes).map(([key, value]) => [key, value === '' ? null : value]));
}
