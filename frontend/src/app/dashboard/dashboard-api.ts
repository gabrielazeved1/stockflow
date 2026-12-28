import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { UtcPeriod } from '../core/format/dates';
import { MovementReason, MovementType } from '../core/format/labels';
import { toParams } from '../core/http/params';

const DASHBOARD_URL = '/api/v1/dashboard';

export interface LowStockItem {
  productId: number;
  sku: string;
  name: string;
  balance: number;
  minQuantity: number;
  shortfall: number;
}

export interface LatestMovement {
  id: number;
  productId: number;
  sku: string;
  productName: string;
  type: MovementType;
  reason: MovementReason;
  quantityDelta: number;
  balanceBefore: number;
  balanceAfter: number;
  createdBy: number;
  createdByName: string;
  occurredAt: string;
}

export interface TopProduct {
  productId: number;
  sku: string;
  name: string;
  active: boolean;
  movements: number;
}

export interface SummaryRow {
  type: MovementType;
  reason: MovementReason;
  movements: number;
  quantity: number;
  // só na contagem física
  increased?: number;
  decreased?: number;
}

export interface Dashboard {
  period: { from: string; to: string };
  activeProducts: number;
  stockValue: { amount: number; label: string; productsWithoutCost: number };
  lowStock: { total: number; items: LowStockItem[] };
  latestMovements: LatestMovement[];
  topProducts: TopProduct[];
  movementSummary: SummaryRow[];
}

@Injectable({ providedIn: 'root' })
export class DashboardApi {
  private readonly http = inject(HttpClient);

  // sem período, a api usa os últimos 30 dias
  get(period: UtcPeriod): Observable<Dashboard> {
    return this.http.get<Dashboard>(DASHBOARD_URL, { params: toParams({ ...period }) });
  }
}
