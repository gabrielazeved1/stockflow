import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { AuditAction, AuditEntityType } from '../core/format/labels';
import { Page } from '../core/http/page';
import { toParams } from '../core/http/params';

const AUDIT_URL = '/api/v1/audit-logs';

export interface AuditLog {
  id: number;
  entityType: AuditEntityType;
  entityId: number;
  action: AuditAction;
  actorId: number;
  actorName: string;
  // cada campo traz { from, to }, menos a troca de senha, gravada como { password: "changed" }
  changes: Record<string, unknown>;
  occurredAt: string;
}

export interface AuditLogSearch {
  entityType?: AuditEntityType | null;
  entityId?: number | null;
  actorId?: number | null;
  from?: string;
  to?: string;
  page?: number;
  size?: number;
}

@Injectable({ providedIn: 'root' })
export class AuditApi {
  private readonly http = inject(HttpClient);

  listAuditLogs(search: AuditLogSearch): Observable<Page<AuditLog>> {
    return this.http.get<Page<AuditLog>>(AUDIT_URL, { params: toParams({ ...search }) });
  }
}
