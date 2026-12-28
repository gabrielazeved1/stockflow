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

export interface UserUpdate {
  name: string;
  email: string;
  role: Role;
  version: number;
}

export interface UserCreate {
  name: string;
  email: string;
  role: Role;
  password: string;
}

@Injectable({ providedIn: 'root' })
export class UsersApi {
  private readonly http = inject(HttpClient);

  listUsers(query: { page?: number; size?: number }): Observable<Page<User>> {
    return this.http.get<Page<User>>(USERS_URL, { params: toParams({ ...query }) });
  }

  getUser(id: number): Observable<User> {
    return this.http.get<User>(`${USERS_URL}/${id}`);
  }

  createUser(body: UserCreate): Observable<User> {
    return this.http.post<User>(USERS_URL, body);
  }

  updateUser(id: number, body: UserUpdate): Observable<User> {
    return this.http.put<User>(`${USERS_URL}/${id}`, body);
  }

  changeUserStatus(id: number, active: boolean): Observable<User> {
    return this.http.patch<User>(`${USERS_URL}/${id}/status`, { active });
  }

  // a troca revoga as renovações da pessoa no servidor (adr-0004)
  changeOwnPassword(currentPassword: string, newPassword: string): Observable<void> {
    return this.http.put<void>(`${USERS_URL}/me/password`, { currentPassword, newPassword });
  }
}
