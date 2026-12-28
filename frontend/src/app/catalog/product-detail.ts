import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject } from '@angular/core';
import { rxResource, toSignal } from '@angular/core/rxjs-interop';
import { MatButtonModule } from '@angular/material/button';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { map } from 'rxjs';
import { Session } from '../core/auth/session';
import { formatMoney, formatQuantity } from '../core/format/decimal';
import { problemOf } from '../core/http/problem';
import { Balance, InventoryApi } from '../inventory/inventory-api';
import { CatalogApi, Product } from './catalog-api';
import { CategoryOption, categoryOptions } from './category-options';

interface Line {
  label: string;
  value: string;
}

@Component({
  selector: 'app-product-detail',
  imports: [MatButtonModule, MatProgressBarModule, RouterLink],
  templateUrl: './product-detail.html',
  styleUrl: './product-detail.scss',
})
export class ProductDetail {
  private readonly api = inject(CatalogApi);
  private readonly inventory = inject(InventoryApi);
  private readonly id = toSignal(inject(ActivatedRoute).paramMap.pipe(map((params) => Number(params.get('id')))), {
    requireSync: true,
  });

  protected readonly canManage = inject(Session).canManage;
  protected readonly product = rxResource({
    params: () => this.id(),
    stream: ({ params }) => this.api.getProduct(params),
  });
  private readonly balance = rxResource({
    params: () => this.id(),
    stream: ({ params }) => this.inventory.getBalance(params),
  });
  private readonly tree = rxResource({ stream: () => this.api.listCategoryTree() });
  protected readonly notFound = computed(() => {
    const error = this.product.error();
    return error instanceof HttpErrorResponse && error.status === 404;
  });
  protected readonly failure = computed(() => {
    const error = this.product.error();
    return error && !this.notFound() ? problemOf(error).detail : null;
  });
  protected readonly lines = computed(() => {
    if (!this.product.hasValue()) {
      return [];
    }
    const categories = this.tree.hasValue() ? categoryOptions(this.tree.value(), { onlyActive: false }) : [];
    return linesOf(this.product.value(), this.balance.hasValue() ? this.balance.value() : null, categories);
  });
}

function linesOf(product: Product, balance: Balance | null, categories: CategoryOption[]): Line[] {
  const money = (value: number | null) => (value === null ? '—' : formatMoney(value));
  const quantity = (value: number) => `${formatQuantity(value, product.unit)} ${product.unit}`;
  const category = categories.find((option) => option.id === product.categoryId)?.label ?? 'Sem categoria';
  const stock = balance
    ? quantity(balance.quantity) + (balance.belowMinimum ? ' · Estoque baixo' : '')
    : 'Indisponível no momento';
  const lines: (Line | null)[] = [
    { label: 'Produto', value: `${product.sku} · ${product.name}` },
    { label: 'Unidade', value: product.unit },
    { label: 'Categoria', value: category },
    { label: 'Preço de custo', value: money(product.costPrice) },
    { label: 'Preço de venda', value: money(product.salePrice) },
    { label: 'Quantidade mínima', value: quantity(product.minQuantity) },
    { label: 'Saldo atual', value: stock },
    { label: 'Situação', value: product.active ? 'Ativo' : 'Inativo' },
    product.description ? { label: 'Descrição', value: product.description } : null,
  ];
  return lines.filter((line): line is Line => line !== null);
}
