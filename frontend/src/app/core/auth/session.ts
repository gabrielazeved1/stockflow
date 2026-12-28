import { computed, inject, Injectable, signal } from '@angular/core';
import { Router } from '@angular/router';
import { Role } from '../format/labels';
import { CurrentUser } from './auth-api';
import { canOpen, screensOf } from './route-access';

export type SessionStatus = 'restoring' | 'authenticated' | 'anonymous';

// fr-007: o dashboard é a tela inicial de quem pode abri-lo, o estoque é a dos demais
const HOME_CANDIDATES = ['/dashboard', '/estoque'];

// o token fica só em memória (adr-0004): nada aqui toca localStorage, sessionStorage ou cookie
@Injectable({ providedIn: 'root' })
export class Session {
  private readonly router = inject(Router);

  private readonly statusSignal = signal<SessionStatus>('restoring');
  private readonly userSignal = signal<CurrentUser | null>(null);
  private readonly tokenSignal = signal<string | null>(null);
  private readonly returnUrlSignal = signal<string | null>(null);

  readonly status = this.statusSignal.asReadonly();
  readonly user = this.userSignal.asReadonly();
  readonly accessToken = this.tokenSignal.asReadonly();
  readonly returnUrl = this.returnUrlSignal.asReadonly();

  readonly role = computed<Role | null>(() => this.userSignal()?.role ?? null);
  readonly isAdmin = computed(() => this.role() === 'ADMIN');
  readonly canManage = computed(() => this.role() === 'ADMIN' || this.role() === 'MANAGER');

  readonly homeUrl = computed(() => {
    const role = this.role();
    if (this.statusSignal() !== 'authenticated' || !role) {
      return '/login';
    }
    const screens = screensOf(this.router.config);
    const home = HOME_CANDIDATES.find((url) =>
      screens.some((screen) => screen.url === url && canOpen(screen, role)),
    );
    return home ?? '/acesso-negado';
  });

  signIn(accessToken: string, user: CurrentUser): void {
    this.tokenSignal.set(accessToken);
    this.userSignal.set(user);
    this.statusSignal.set('authenticated');
  }

  updateToken(accessToken: string): void {
    this.tokenSignal.set(accessToken);
  }

  updateUser(user: CurrentUser): void {
    this.userSignal.set(user);
  }

  clear(): void {
    this.tokenSignal.set(null);
    this.userSignal.set(null);
    this.statusSignal.set('anonymous');
  }

  // só caminhos internos, para o retorno depois do login não virar redirecionamento aberto
  rememberReturn(url: string): void {
    this.returnUrlSignal.set(isInternalPath(url) ? url : null);
  }

  forgetReturn(): void {
    this.returnUrlSignal.set(null);
  }
}

function isInternalPath(url: string): boolean {
  return url.startsWith('/') && !url.startsWith('//') && !url.startsWith('/\\');
}
