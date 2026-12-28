import { afterNextRender, Component, computed, ElementRef, inject, Injector, viewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatListModule } from '@angular/material/list';
import { MatSidenavModule } from '@angular/material/sidenav';
import { MatToolbarModule } from '@angular/material/toolbar';
import { NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { filter } from 'rxjs';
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
  private readonly injector = inject(Injector);
  private readonly content = viewChild.required<ElementRef<HTMLElement>>('content');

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

  constructor() {
    // sem isso o foco fica no link clicado e o leitor de tela não percebe que a tela mudou
    let previousPath: string | null = null;
    this.router.events
      .pipe(
        filter((event): event is NavigationEnd => event instanceof NavigationEnd),
        takeUntilDestroyed(),
      )
      .subscribe((event) => {
        const path = event.urlAfterRedirects.split(/[?#]/)[0];
        // filtro e página mudam só a query string, e o foco deve ficar no campo que a pessoa usa
        const screenChanged = previousPath !== null && path !== previousPath;
        previousPath = path;
        if (screenChanged) {
          afterNextRender(() => this.focusScreenHeading(), { injector: this.injector });
        }
      });
  }

  protected skipToContent(event: Event): void {
    event.preventDefault();
    this.content().nativeElement.focus();
  }

  private focusScreenHeading(): void {
    const main = this.content().nativeElement;
    const heading = main.querySelector<HTMLElement>('h1');
    if (!heading) {
      main.focus();
      return;
    }
    heading.tabIndex = -1;
    heading.focus();
  }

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
