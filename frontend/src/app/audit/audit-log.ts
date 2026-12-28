import { Component, computed, inject } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSelectModule } from '@angular/material/select';
import { MatTableModule } from '@angular/material/table';
import { RouterLink } from '@angular/router';
import { map } from 'rxjs';
import { dayRangeToUtc, formatDateTime } from '../core/format/dates';
import { auditActionLabels, AuditEntityType, auditEntityLabels, Role, roleLabels } from '../core/format/labels';
import { problemOf } from '../core/http/problem';
import { listQuery } from '../core/list/list-query';
import { UsersApi } from '../users/users-api';
import { AuditApi, AuditLog } from './audit-api';

const PAGE_SIZE = 20;
// a api limita a página em 100, o bastante para a equipe de uma loja
const USERS_PAGE_SIZE = 100;

const ENTITY_SLUGS: Record<AuditEntityType, string> = {
  PRODUCT: 'produto',
  CATEGORY: 'categoria',
  SUPPLIER: 'fornecedor',
  USER: 'usuario',
};
const ENTITY_TYPES = Object.keys(ENTITY_SLUGS) as AuditEntityType[];

const FIELD_LABELS: Record<string, string> = {
  sku: 'SKU',
  name: 'Nome',
  unit: 'Unidade',
  minQuantity: 'Quantidade mínima',
  description: 'Descrição',
  categoryId: 'Categoria',
  costPrice: 'Preço de custo',
  salePrice: 'Preço de venda',
  active: 'Ativo',
  parentId: 'Categoria pai',
  legalName: 'Razão social',
  contactName: 'Contato',
  cnpj: 'CNPJ',
  email: 'E-mail',
  phone: 'Telefone',
  street: 'Logradouro',
  number: 'Número',
  complement: 'Complemento',
  district: 'Bairro',
  city: 'Cidade',
  state: 'UF',
  zipCode: 'CEP',
  role: 'Perfil',
};

export interface FieldChange {
  label: string;
  from: string | null;
  to: string | null;
}

@Component({
  selector: 'app-audit-log',
  imports: [
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    MatPaginatorModule,
    MatProgressBarModule,
    MatSelectModule,
    MatTableModule,
    RouterLink,
  ],
  templateUrl: './audit-log.html',
  styleUrl: './audit-log.scss',
})
export class AuditLogPage {
  private readonly api = inject(AuditApi);
  private readonly usersApi = inject(UsersApi);
  private readonly query = listQuery();

  protected readonly columns = ['occurredAt', 'entity', 'action', 'actorName', 'changes'];
  protected readonly pageSize = PAGE_SIZE;
  protected readonly entityTypes = ENTITY_TYPES;
  protected readonly entityLabels = auditEntityLabels;
  protected readonly pageIndex = this.query.pageIndex;

  protected readonly entityType = computed(() => {
    const slug = this.query.text('entidade')();
    return ENTITY_TYPES.find((type) => ENTITY_SLUGS[type] === slug) ?? null;
  });
  protected readonly entityId = computed(() => Number(this.query.text('id')()) || null);
  protected readonly actorId = computed(() => Number(this.query.text('autor')()) || null);
  protected readonly from = this.query.text('de');
  protected readonly to = this.query.text('ate');

  protected readonly records = rxResource({
    params: () => ({
      entityType: this.entityType(),
      entityId: this.entityId(),
      actorId: this.actorId(),
      ...dayRangeToUtc(this.from() || null, this.to() || null),
      page: this.pageIndex(),
      size: PAGE_SIZE,
    }),
    stream: ({ params }) => this.api.listAuditLogs(params),
  });
  protected readonly users = rxResource({
    stream: () => this.usersApi.listUsers({ size: USERS_PAGE_SIZE }).pipe(map((page) => page.content)),
  });
  protected readonly failure = computed(() => {
    const error = this.records.error();
    return error ? problemOf(error).detail : null;
  });

  protected chooseEntityType(type: AuditEntityType | null): void {
    this.query.filter({ entidade: type ? ENTITY_SLUGS[type] : null });
  }

  protected chooseEntityId(value: string): void {
    this.query.filter({ id: Number(value) > 0 ? Number(value) : null });
  }

  protected chooseActor(id: number | null): void {
    this.query.filter({ autor: id });
  }

  protected choosePeriod(edge: 'de' | 'ate', day: string): void {
    this.query.filter({ [edge]: day });
  }

  protected changePage(event: PageEvent): void {
    this.query.goToPage(event.pageIndex);
  }

  protected dateTime(record: AuditLog): string {
    return formatDateTime(record.occurredAt);
  }

  protected entityOf(record: AuditLog): string {
    return `${auditEntityLabels[record.entityType]} #${record.entityId}`;
  }

  protected actionOf(record: AuditLog): string {
    return auditActionLabels[record.action];
  }

  protected linkOf(record: AuditLog): (string | number)[] {
    switch (record.entityType) {
      case 'PRODUCT':
        return ['/produtos', record.entityId];
      case 'SUPPLIER':
        return ['/fornecedores', record.entityId, 'editar'];
      case 'USER':
        return ['/usuarios', record.entityId, 'editar'];
      case 'CATEGORY':
        return ['/categorias'];
    }
  }

  protected changesOf(record: AuditLog): FieldChange[] {
    return Object.entries(record.changes).map(([field, change]) => {
      if (field === 'password') {
        return { label: 'Senha alterada', from: null, to: null };
      }
      const { from, to } = (change ?? {}) as { from?: unknown; to?: unknown };
      return { label: FIELD_LABELS[field] ?? field, from: valueOf(field, from), to: valueOf(field, to) };
    });
  }
}

function valueOf(field: string, value: unknown): string {
  if (value === null || value === undefined || value === '') {
    return '—';
  }
  if (typeof value === 'boolean') {
    return value ? 'Sim' : 'Não';
  }
  if (field === 'role' && typeof value === 'string' && value in roleLabels) {
    return roleLabels[value as Role];
  }
  return String(value);
}
