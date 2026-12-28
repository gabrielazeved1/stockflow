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
import { problemOf } from '../core/http/problem';
import { listQuery } from '../core/list/list-query';
import { formatCnpj } from './cnpj';
import { Supplier, SuppliersApi } from './suppliers-api';

const PAGE_SIZE = 20;

type StatusFilter = 'ativos' | 'inativos';

const ACTIVE_OF: Record<StatusFilter, boolean> = { ativos: true, inativos: false };

@Component({
  selector: 'app-supplier-list',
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
  templateUrl: './supplier-list.html',
  styleUrl: './supplier-list.scss',
})
export class SupplierList {
  private readonly api = inject(SuppliersApi);
  private readonly query = listQuery();

  protected readonly columns = ['legalName', 'cnpj', 'contact', 'status', 'actions'];
  protected readonly pageSize = PAGE_SIZE;
  protected readonly q = this.query.text('q');
  protected readonly status = computed(() => {
    const status = this.query.text('situacao')();
    return status in ACTIVE_OF ? (status as StatusFilter) : null;
  });
  protected readonly pageIndex = this.query.pageIndex;

  protected readonly suppliers = rxResource({
    params: () => {
      const status = this.status();
      return { q: this.q(), active: status ? ACTIVE_OF[status] : null, page: this.pageIndex(), size: PAGE_SIZE };
    },
    stream: ({ params }) => this.api.listSuppliers(params),
  });
  protected readonly failure = computed(() => {
    const error = this.suppliers.error();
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

  protected chooseStatus(status: StatusFilter | null): void {
    this.query.filter({ situacao: status });
  }

  protected changePage(event: PageEvent): void {
    this.query.goToPage(event.pageIndex);
  }

  protected toggleStatus(supplier: Supplier): void {
    this.statusFailure.set(null);
    this.changing.set(supplier.id);
    this.api.changeSupplierStatus(supplier.id, !supplier.active).subscribe({
      next: () => {
        this.changing.set(null);
        this.suppliers.reload();
      },
      error: (error: unknown) => {
        this.changing.set(null);
        this.statusFailure.set(problemOf(error).detail);
      },
    });
  }

  protected cnpj(supplier: Supplier): string {
    return supplier.cnpj ? formatCnpj(supplier.cnpj) : '—';
  }

  protected contact(supplier: Supplier): string {
    return [supplier.contactName, supplier.phone ?? supplier.email].filter(Boolean).join(' · ') || '—';
  }
}
