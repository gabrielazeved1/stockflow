import { HttpClient, HttpErrorResponse, HttpResponse } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { catchError, map, Observable, throwError, timeout, TimeoutError } from 'rxjs';
import { MovementReason, MovementType, UnitOfMeasure } from '../core/format/labels';
import { Page } from '../core/http/page';
import { toParams } from '../core/http/params';

const INVENTORY_URL = '/api/v1/inventory';
const MOVEMENTS_URL = '/api/v1/stock-movements';
// research r7: sem resposta nesse tempo, o resultado é desconhecido e o reenvio usa a mesma chave
const RECORD_TIMEOUT_MS = 15_000;

const recordPaths: Record<MovementType, string> = {
  INBOUND: 'inbound',
  OUTBOUND: 'outbound',
  ADJUSTMENT: 'adjustments',
};

export interface Balance {
  productId: number;
  sku: string;
  name: string;
  unit: UnitOfMeasure;
  quantity: number;
  minQuantity: number;
  belowMinimum: boolean;
  active: boolean;
  updatedAt: string;
}

export interface Movement {
  id: number;
  productId: number;
  sku: string;
  productName: string;
  type: MovementType;
  reason: MovementReason;
  quantityDelta: number;
  balanceBefore: number;
  balanceAfter: number;
  countedQuantity: number | null;
  unitCost: number | null;
  notes: string | null;
  createdBy: number;
  createdByName: string;
  occurredAt: string;
  supplierId: number | null;
  supplierName: string | null;
}

export interface BalanceQuery {
  q?: string;
  belowMinimum?: boolean | null;
  page: number;
  size: number;
}

export interface MovementQuery {
  productId?: number | null;
  type?: MovementType | null;
  reason?: MovementReason | null;
  userId?: number | null;
  from?: string;
  to?: string;
  page: number;
  size: number;
}

export interface RecordedMovement {
  movement: Movement;
  replayed: boolean;
}

@Injectable({ providedIn: 'root' })
export class InventoryApi {
  private readonly http = inject(HttpClient);

  listBalances(query: BalanceQuery): Observable<Page<Balance>> {
    return this.http.get<Page<Balance>>(INVENTORY_URL, { params: toParams({ ...query }) });
  }

  getBalance(productId: number): Observable<Balance> {
    return this.http.get<Balance>(`${INVENTORY_URL}/${productId}`);
  }

  listMovements(query: MovementQuery): Observable<Page<Movement>> {
    return this.http.get<Page<Movement>>(MOVEMENTS_URL, { params: toParams({ ...query }) });
  }

  getMovement(id: number): Observable<Movement> {
    return this.http.get<Movement>(`${MOVEMENTS_URL}/${id}`);
  }

  record(type: MovementType, body: object, idempotencyKey: string): Observable<RecordedMovement> {
    return this.http
      .post<Movement>(`${MOVEMENTS_URL}/${recordPaths[type]}`, body, {
        headers: { 'Idempotency-Key': idempotencyKey },
        observe: 'response',
      })
      .pipe(
        timeout({ first: RECORD_TIMEOUT_MS }),
        catchError((error: unknown) =>
          throwError(() => (error instanceof TimeoutError ? timedOut() : error)),
        ),
        map((response: HttpResponse<Movement>) => ({
          movement: response.body as Movement,
          replayed: response.headers.get('Idempotent-Replayed') === 'true',
        })),
      );
  }
}

// o tempo esgotado vira status 0, o mesmo caso de rede: não dá para saber se o servidor gravou
function timedOut(): HttpErrorResponse {
  return new HttpErrorResponse({ status: 0, statusText: 'Tempo esgotado', url: MOVEMENTS_URL });
}
