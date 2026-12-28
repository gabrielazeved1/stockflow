import { Component, computed, inject } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatListModule } from '@angular/material/list';
import { MatSidenavModule } from '@angular/material/sidenav';
import { MatToolbarModule } from '@angular/material/toolbar';
import { Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { AuthApi } from '../auth/auth-api';
import { announceLogout } from '../auth/cross-tab';
import { canOpen, screensOf } from '../auth/route-access';
import { Session } from '../auth/session';
import { roleLabels } from '../format/labels';

interface MenuItem {
  url: string;
  label: string;
}

@Component({
  selector: 'app-shell',
  imports: [
    MatButtonModule,
    MatIconModule,
    MatListModule,
    MatSidenavModule,
    MatToolbarModule,
    RouterLink,
    RouterLinkActive,
    RouterOutlet,
  ],
  templateUrl: './shell.html',
  styleUrl: './shell.scss',
})
export class Shell {
  private readonly session = inject(Session);
  private readonly authApi = inject(AuthApi);
  private readonly router = inject(Router);

  protected readonly user = this.session.user;
  protected readonly roleLabel = computed(() => {
    const role = this.session.role();
    return role ? roleLabels[role] : '';
  });

  // o menu nasce das rotas registradas, então só aparece item de tela que já existe
  protected readonly menu = computed<MenuItem[]>(() => {
    const role = this.session.role();
    if (!role) {
      return [];
    }
    return screensOf(this.router.config)
      .filter((screen) => screen.menu && canOpen(screen, role))
      .sort((a, b) => (a.menu?.order ?? 0) - (b.menu?.order ?? 0))
      .map((screen) => ({ url: screen.url, label: screen.menu?.label ?? '' }));
  });

  protected logout(): void {
    // a sessão termina neste navegador mesmo que o servidor não responda
    this.authApi.logout().subscribe({
      complete: () => this.endSession(),
      error: () => this.endSession(),
    });
  }

  private endSession(): void {
    announceLogout();
    this.session.clear();
    void this.router.navigate(['/login']);
  }
}
