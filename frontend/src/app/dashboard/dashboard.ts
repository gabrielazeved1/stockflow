import { Component, computed, inject } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { RouterLink } from '@angular/router';
import { dayRangeToUtc, formatDate, formatDateTime } from '../core/format/dates';
import { formatMoney, formatQuantityWithoutUnit } from '../core/format/decimal';
import { MovementReason, movementReasonLabels, MovementType, movementTypeLabels } from '../core/format/labels';
import { problemOf } from '../core/http/problem';
import { listQuery } from '../core/list/list-query';
import { Dashboard, DashboardApi, SummaryRow } from './dashboard-api';
import { KpiCard } from './kpi-card';

const COUNT = new Intl.NumberFormat('pt-BR', { maximumFractionDigits: 0 });

@Component({
  selector: 'app-dashboard',
  imports: [KpiCard, MatButtonModule, MatFormFieldModule, MatInputModule, MatProgressBarModule, RouterLink],
  templateUrl: './dashboard.html',
  styleUrl: './dashboard.scss',
})
export class DashboardPage {
  private readonly api = inject(DashboardApi);
  private readonly query = listQuery();

  protected readonly from = this.query.text('de');
  protected readonly to = this.query.text('ate');
  protected readonly dashboard = rxResource({
    params: () => dayRangeToUtc(this.from() || null, this.to() || null),
    stream: ({ params }) => this.api.get(params),
  });
  protected readonly failure = computed(() => {
    const error = this.dashboard.error();
    return error ? problemOf(error).detail : null;
  });
  protected readonly data = computed(() => (this.dashboard.hasValue() ? this.dashboard.value() : null));
  protected readonly period = computed(() => {
    const data = this.data();
    return data ? periodOf(data) : '';
  });
  protected readonly withoutMovements = computed(
    () => this.data()?.movementSummary.every((row) => row.movements === 0) ?? true,
  );
  protected readonly totalMovements = computed(
    () => this.data()?.movementSummary.reduce((total, row) => total + row.movements, 0) ?? 0,
  );
  private readonly mostMovements = computed(() =>
    Math.max(0, ...(this.data()?.movementSummary.map((row) => row.movements) ?? [])),
  );
  private readonly topMovements = computed(() => this.data()?.topProducts[0]?.movements ?? 0);

  protected choosePeriod(edge: 'de' | 'ate', day: string): void {
    this.query.filter({ [edge]: day });
  }

  // a barra mede a contagem do motivo contra a maior do período
  protected barWidth(row: SummaryRow): string {
    const most = this.mostMovements();
    return `${most === 0 ? 0 : (row.movements / most) * 100}%`;
  }

  // o ranking vem ordenado da api, então o primeiro é a referência das barras
  protected rankWidth(movements: number): string {
    const top = this.topMovements();
    return `${top === 0 ? 0 : (movements / top) * 100}%`;
  }

  protected coverage(balance: number, minimum: number): string {
    return `${minimum <= 0 ? 0 : Math.min(100, Math.max(0, (balance / minimum) * 100))}%`;
  }

  protected movementsOf(type: MovementType): number {
    return (this.data()?.movementSummary ?? [])
      .filter((row) => row.type === type)
      .reduce((total, row) => total + row.movements, 0);
  }

  protected withoutCost(count: number): string {
    return count === 1
      ? '1 produto com saldo está sem custo e ficou fora do valor'
      : `${COUNT.format(count)} produtos com saldo estão sem custo e ficaram fora do valor`;
  }

  protected typeName(type: MovementType): string {
    return movementTypeLabels[type];
  }

  protected reasonName(reason: MovementReason): string {
    return movementReasonLabels[reason];
  }

  protected typeClass(type: MovementType): string {
    return type.toLowerCase();
  }

  protected reasonLabel(row: SummaryRow): string {
    return movementReasonLabels[row.reason];
  }

  protected typeLabel(row: SummaryRow): string {
    return movementTypeLabels[row.type];
  }

  protected count(value: number): string {
    return COUNT.format(value);
  }

  protected quantity(value: number, signed = false): string {
    return formatQuantityWithoutUnit(value, { signed });
  }

  protected money(value: number): string {
    return formatMoney(value);
  }

  protected dateTime(instant: string): string {
    return formatDateTime(instant);
  }
}

// o fim do período é exclusivo: mostra o último dia que entrou nele
function periodOf(data: Dashboard): string {
  const lastInstant = new Date(Date.parse(data.period.to) - 1).toISOString();
  return `${formatDate(data.period.from)} a ${formatDate(lastInstant)}`;
}
