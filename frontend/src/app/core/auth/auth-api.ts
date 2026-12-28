import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { Role } from '../format/labels';

export const LOGIN_URL = '/api/v1/auth/login';
export const REFRESH_URL = '/api/v1/auth/refresh';
export const LOGOUT_URL = '/api/v1/auth/logout';
export const ME_URL = '/api/v1/users/me';

export interface TokenResponse {
  accessToken: string;
  tokenType: string;
  expiresIn: number;
}

export interface CurrentUser {
  id: number;
  name: string;
  email: string;
  role: Role;
  active: boolean;
  createdAt: string;
}

@Injectable({ providedIn: 'root' })
export class AuthApi {
  private readonly http = inject(HttpClient);

  login(email: string, password: string): Observable<TokenResponse> {
    return this.http.post<TokenResponse>(LOGIN_URL, { email, password });
  }

  refresh(): Observable<TokenResponse> {
    return this.http.post<TokenResponse>(REFRESH_URL, null);
  }

  logout(): Observable<void> {
    return this.http.post<void>(LOGOUT_URL, null);
  }

  me(): Observable<CurrentUser> {
    return this.http.get<CurrentUser>(ME_URL);
  }
}
