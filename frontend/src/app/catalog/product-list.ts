import { Component, computed, effect, inject, signal } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSelectModule } from '@angular/material/select';
import { MatTableModule } from '@angular/material/table';
import { RouterLink } from '@angular/router';
import { Session } from '../core/auth/session';
import { formatMoney } from '../core/format/decimal';
import { problemOf } from '../core/http/problem';
import { listQuery } from '../core/list/list-query';
import { CatalogApi, Product } from './catalog-api';
import { categoryOptions } from './category-options';

const PAGE_SIZE = 20;

type StatusFilter = 'ativos' | 'inativos';

const ACTIVE_OF: Record<StatusFilter, boolean> = { ativos: true, inativos: false };

@Component({
  selector: 'app-product-list',
  imports: [
    MatButtonModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatPaginatorModule,
    MatProgressBarModule,
    MatSelectModule,
    MatTableModule,
    ReactiveFormsModule,
    RouterLink,
  ],
  templateUrl: './product-list.html',
  styleUrl: './product-list.scss',
})
export class ProductList {
  private readonly api = inject(CatalogApi);
  private readonly query = listQuery();

  protected readonly canManage = inject(Session).canManage;
  protected readonly pageSize = PAGE_SIZE;
  protected readonly q = this.query.text('q');
  protected readonly categoryId = computed(() => Number(this.query.text('categoria')()) || null);
  protected readonly status = computed(() => {
    const status = this.query.text('situacao')();
    return status in ACTIVE_OF ? (status as StatusFilter) : null;
  });
  protected readonly pageIndex = this.query.pageIndex;
  protected readonly columns = computed(() => [
    'sku',
    'name',
    'unit',
    'salePrice',
    'status',
    ...(this.canManage() ? ['actions'] : []),
  ]);

  protected readonly products = rxResource({
    params: () => {
      const status = this.status();
      return {
        q: this.q(),
        categoryId: this.categoryId(),
        active: status ? ACTIVE_OF[status] : null,
        page: this.pageIndex(),
        size: PAGE_SIZE,
      };
    },
    stream: ({ params }) => this.api.listProducts(params),
  });
  private readonly tree = rxResource({ stream: () => this.api.listCategoryTree() });
  protected readonly categories = computed(() =>
    this.tree.hasValue() ? categoryOptions(this.tree.value(), { onlyActive: false }) : [],
  );
  protected readonly failure = computed(() => {
    const error = this.products.error();
    return error ? problemOf(error).detail : null;
  });
  protected readonly statusFailure = signal<string | null>(null);
  protected readonly changing = signal<number | null>(null);

  protected readonly searchForm = new FormGroup({ q: new FormControl('', { nonNullable: true }) });

  constructor() {
    // voltar no navegador muda o endereço, e a caixa de busca acompanha
    effect(() => this.searchForm.controls.q.setValue(this.q()));
  }

  protected submitSearch(): void {
    this.query.filter({ q: this.searchForm.controls.q.value.trim() });
  }

  protected chooseCategory(id: number | null): void {
    this.query.filter({ categoria: id });
  }

  protected chooseStatus(status: StatusFilter | null): void {
    this.query.filter({ situacao: status });
  }

  protected changePage(event: PageEvent): void {
    this.query.goToPage(event.pageIndex);
  }

  protected toggleStatus(product: Product): void {
    this.statusFailure.set(null);
    this.changing.set(product.id);
    this.api.changeProductStatus(product.id, !product.active).subscribe({
      next: () => {
        this.changing.set(null);
        this.products.reload();
      },
      error: (error: unknown) => {
        this.changing.set(null);
        this.statusFailure.set(problemOf(error).detail);
      },
    });
  }

  protected price(product: Product): string {
    return product.salePrice === null ? '—' : formatMoney(product.salePrice);
  }
}
