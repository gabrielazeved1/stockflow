import { HttpParams } from '@angular/common/http';

export type QueryValue = string | number | boolean | null | undefined;

// filtro vazio não vai para a api, assim o servidor aplica o padrão dele
// false segue, porque filtra tanto quanto true (só os inativos, por exemplo)
export function toParams(values: Record<string, QueryValue>): HttpParams {
  let params = new HttpParams();
  for (const [key, value] of Object.entries(values)) {
    if (value !== null && value !== undefined && value !== '') {
      params = params.set(key, String(value));
    }
  }
  return params;
}
