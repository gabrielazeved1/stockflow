import { Component, computed, inject } from '@angular/core';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCheckboxModule } from '@angular/material/checkbox';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSelectModule } from '@angular/material/select';
import { MatTableModule } from '@angular/material/table';
import { RouterLink } from '@angular/router';
import { map } from 'rxjs';
import { ProductPick, ProductPicker } from '../catalog/product-picker';
import { Session } from '../core/auth/session';
import { dayRangeToUtc, formatDateTime } from '../core/format/dates';
import { formatQuantityWithoutUnit } from '../core/format/decimal';
import {
  MovementReason,
  movementReasonLabels,
  MovementType,
  movementTypeLabels,
  reasonsOf,
} from '../core/format/labels';
import { problemOf } from '../core/http/problem';
import { listQuery } from '../core/list/list-query';
import { UsersApi } from '../users/users-api';
import { InventoryApi, Movement } from './inventory-api';
import { slugOf, typeOfSlug } from './movement-slug';

const PAGE_SIZE = 20;
// a api limita a página em 100, o bastante para a equipe de uma loja
const USERS_PAGE_SIZE = 100;
const ALL_TYPES: MovementType[] = ['INBOUND', 'OUTBOUND', 'ADJUSTMENT'];

@Component({
  selector: 'app-movement-history',
  imports: [
    MatButtonModule,
    MatCheckboxModule,
    MatFormFieldModule,
    MatInputModule,
    MatPaginatorModule,
    MatProgressBarModule,
    MatSelectModule,
    MatTableModule,
    ProductPicker,
    RouterLink,
  ],
  templateUrl: './movement-history.html',
  styleUrl: './movement-history.scss',
})
export class MovementHistory {
  private readonly api = inject(InventoryApi);
  private readonly usersApi = inject(UsersApi);
  private readonly session = inject(Session);
  private readonly query = listQuery();

  protected readonly columns = [
    'occurredAt',
    'product',
    'type',
    'reason',
    'quantityDelta',
    'balanceBefore',
    'balanceAfter',
    'createdByName',
  ];
  protected readonly pageSize = PAGE_SIZE;
  protected readonly typeLabels = movementTypeLabels;
  protected readonly reasonLabels = movementReasonLabels;
  protected readonly types = ALL_TYPES;
  protected readonly isAdmin = this.session.isAdmin;
  protected readonly canManage = this.session.canManage;
  protected readonly pageIndex = this.query.pageIndex;

  protected readonly type = computed(() => typeOfSlug(this.query.text('tipo')() || null));
  protected readonly reasons = computed(() => {
    const type = this.type();
    return type ? reasonsOf(type) : ALL_TYPES.flatMap(reasonsOf);
  });
  protected readonly reason = computed(() => {
    const reason = this.query.text('motivo')() as MovementReason;
    return this.reasons().includes(reason) ? reason : null;
  });
  protected readonly productId = computed(() => Number(this.query.text('produto')()) || null);
  protected readonly from = this.query.text('de');
  protected readonly to = this.query.text('ate');
  protected readonly chosenUser = computed(() => Number(this.query.text('usuario')()) || null);
  protected readonly onlyMine = computed(() => this.query.text('minhas')() === '1');
  private readonly userId = computed(() =>
    this.isAdmin() ? this.chosenUser() : this.onlyMine() ? (this.session.user()?.id ?? null) : null,
  );

  protected readonly movements = rxResource({
    params: () => ({
      productId: this.productId(),
      type: this.type(),
      reason: this.reason(),
      userId: this.userId(),
      ...dayRangeToUtc(this.from() || null, this.to() || null),
      page: this.pageIndex(),
      size: PAGE_SIZE,
    }),
    stream: ({ params }) => this.api.listMovements(params),
  });
  protected readonly users = rxResource({
    params: () => (this.isAdmin() ? USERS_PAGE_SIZE : undefined),
    stream: ({ params }) => this.usersApi.listUsers({ size: params }).pipe(map((page) => page.content)),
  });
  protected readonly failure = computed(() => {
    const error = this.movements.error();
    return error ? problemOf(error).detail : null;
  });

  protected readonly productFilter = new FormControl<ProductPick | null>(null);

  constructor() {
    // o seletor também emite ao carregar o produto do endereço: só filtra quando a escolha muda de fato
    this.productFilter.valueChanges.pipe(takeUntilDestroyed()).subscribe((product) => {
      const id = product?.id ?? null;
      if (id !== this.productId()) {
        this.query.filter({ produto: id });
      }
    });
  }

  protected chooseType(type: MovementType | null): void {
    const reason = this.reason();
    const keepReason = type !== null && reason !== null && reasonsOf(type).includes(reason);
    this.query.filter({ tipo: type ? slugOf(type) : null, motivo: keepReason ? reason : null });
  }

  protected chooseReason(reason: MovementReason | null): void {
    this.query.filter({ motivo: reason });
  }

  protected choosePeriod(edge: 'de' | 'ate', day: string): void {
    this.query.filter({ [edge]: day });
  }

  protected chooseUser(id: number | null): void {
    this.query.filter({ usuario: id });
  }

  protected toggleOnlyMine(checked: boolean): void {
    this.query.filter({ minhas: checked ? 1 : null });
  }

  protected changePage(event: PageEvent): void {
    this.query.goToPage(event.pageIndex);
  }

  protected typeLabelOf(movement: Movement): string {
    return movementTypeLabels[movement.type];
  }

  protected reasonLabelOf(movement: Movement): string {
    return movementReasonLabels[movement.reason];
  }

  protected dateTime(instant: string): string {
    return formatDateTime(instant);
  }

  protected quantity(value: number, signed = false): string {
    return formatQuantityWithoutUnit(value, { signed });
  }
}
