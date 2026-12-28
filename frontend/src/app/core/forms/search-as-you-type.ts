import { Signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormControl } from '@angular/forms';
import { catchError, debounceTime, distinctUntilChanged, filter, map, Observable, of, switchMap } from 'rxjs';
import { problemOf } from '../http/problem';

const SEARCH_DELAY_MS = 300;
const MIN_LENGTH = 2;

export interface SearchState<T> {
  options: T[];
  failure: string | null;
}

// busca de autocomplete: espera a pessoa parar de digitar e ignora o texto quando já é uma opção escolhida
// precisa rodar num contexto de injeção, como o inicializador de um campo de componente
export function searchAsYouType<T>(
  text: FormControl<string | T>,
  search: (q: string) => Observable<T[]>,
): Signal<SearchState<T>> {
  return toSignal(
    text.valueChanges.pipe(
      filter((value): value is string => typeof value === 'string'),
      map((value) => value.trim()),
      debounceTime(SEARCH_DELAY_MS),
      distinctUntilChanged(),
      switchMap((q) =>
        q.length < MIN_LENGTH
          ? of({ options: [], failure: null })
          : search(q).pipe(
              map((options) => ({ options, failure: null })),
              catchError((error: unknown) => of({ options: [], failure: problemOf(error).detail })),
            ),
      ),
    ),
    { initialValue: { options: [], failure: null } },
  );
}
