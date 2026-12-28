import { HttpParams } from '@angular/common/http';

export type QueryValue = string | number | boolean | null | undefined;

// filtro vazio ou desligado não vai para a api, assim o servidor aplica o padrão dele
export function toParams(values: Record<string, QueryValue>): HttpParams {
  let params = new HttpParams();
  for (const [key, value] of Object.entries(values)) {
    if (value !== null && value !== undefined && value !== '' && value !== false) {
      params = params.set(key, String(value));
    }
  }
  return params;
}
