import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { Role } from '../core/format/labels';
import { Page } from '../core/http/page';
import { toParams } from '../core/http/params';

const USERS_URL = '/api/v1/users';

export interface User {
  id: number;
  name: string;
  email: string;
  role: Role;
  active: boolean;
  createdAt: string;
  updatedAt: string;
  version: number;
}

@Injectable({ providedIn: 'root' })
export class UsersApi {
  private readonly http = inject(HttpClient);

  listUsers(query: { page?: number; size?: number }): Observable<Page<User>> {
    return this.http.get<Page<User>>(USERS_URL, { params: toParams({ ...query }) });
  }
}
