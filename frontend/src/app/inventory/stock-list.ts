import { Component, computed, effect, inject } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSlideToggleModule } from '@angular/material/slide-toggle';
import { MatTableModule } from '@angular/material/table';
import { Params, RouterLink } from '@angular/router';
import { Session } from '../core/auth/session';
import { formatQuantity } from '../core/format/decimal';
import { MovementType } from '../core/format/labels';
import { problemOf } from '../core/http/problem';
import { listQuery } from '../core/list/list-query';
import { Balance, InventoryApi } from './inventory-api';
import { slugOf } from './movement-slug';

const PAGE_SIZE = 20;

interface Action {
  label: string;
  type: MovementType;
}

@Component({
  selector: 'app-stock-list',
  imports: [
    MatButtonModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatPaginatorModule,
    MatProgressBarModule,
    MatSlideToggleModule,
    MatTableModule,
    ReactiveFormsModule,
    RouterLink,
  ],
  templateUrl: './stock-list.html',
  styleUrl: './stock-list.scss',
})
export class StockList {
  private readonly api = inject(InventoryApi);
  private readonly session = inject(Session);
  private readonly query = listQuery();

  protected readonly columns = ['sku', 'name', 'unit', 'quantity', 'minQuantity', 'status', 'actions'];
  protected readonly pageSize = PAGE_SIZE;
  protected readonly q = this.query.text('q');
  protected readonly lowOnly = computed(() => this.query.text('baixo')() === '1');
  protected readonly pageIndex = this.query.pageIndex;

  protected readonly balances = rxResource({
    params: () => ({ q: this.q(), belowMinimum: this.lowOnly() || null, page: this.pageIndex(), size: PAGE_SIZE }),
    stream: ({ params }) => this.api.listBalances(params),
  });
  protected readonly failure = computed(() => {
    const error = this.balances.error();
    return error ? problemOf(error).detail : null;
  });
  protected readonly actions = computed<Action[]>(() => [
    { label: 'Entrada', type: 'INBOUND' },
    { label: 'Saída', type: 'OUTBOUND' },
    ...(this.session.canManage() ? [{ label: 'Ajuste', type: 'ADJUSTMENT' as const }] : []),
  ]);

  protected readonly searchForm = new FormGroup({ q: new FormControl('', { nonNullable: true }) });

  constructor() {
    // voltar no navegador muda o endereço, e a caixa de busca acompanha
    effect(() => this.searchForm.controls.q.setValue(this.q()));
  }

  protected submitSearch(): void {
    this.query.filter({ q: this.searchForm.controls.q.value.trim() });
  }

  protected toggleLowOnly(checked: boolean): void {
    this.query.filter({ baixo: checked ? 1 : null });
  }

  protected changePage(event: PageEvent): void {
    this.query.goToPage(event.pageIndex);
  }

  protected formOf(balance: Balance, type: MovementType): Params {
    return { tipo: slugOf(type), produto: balance.productId, origem: 'estoque' };
  }

  protected quantity(balance: Balance, value: number): string {
    return formatQuantity(value, balance.unit);
  }
}
