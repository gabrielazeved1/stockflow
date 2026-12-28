import { DestroyRef, inject } from '@angular/core';
import { Router } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { AuthApi } from './auth-api';
import { onLogoutElsewhere, withRefreshLock } from './cross-tab';
import { Session } from './session';

// roda antes da primeira navegação: o cookie de renovação, se ainda valer, devolve a sessão após recarregar
export async function restoreSession(): Promise<void> {
  const authApi = inject(AuthApi);
  const session = inject(Session);
  const router = inject(Router);

  const stopListening = onLogoutElsewhere(() => {
    // o aviso chega também aos outros ouvintes desta aba: quem já saiu cuidou da própria navegação
    if (session.status() === 'anonymous') {
      return;
    }
    session.clear();
    void router.navigate(['/login']);
  });
  inject(DestroyRef).onDestroy(stopListening);

  try {
    const { accessToken } = await withRefreshLock(() => firstValueFrom(authApi.refresh()));
    // o token entra antes do perfil para o interceptor autenticar o /users/me
    session.updateToken(accessToken);
    const user = await firstValueFrom(authApi.me());
    session.signIn(accessToken, user);
  } catch {
    // sem cookie válido, sem rede ou sem perfil, a aplicação abre na tela de login em vez de travar
    session.clear();
  }
}
