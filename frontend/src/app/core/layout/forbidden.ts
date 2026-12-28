import { Component, inject } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { RouterLink } from '@angular/router';
import { Session } from '../auth/session';

@Component({
  selector: 'app-forbidden',
  imports: [MatButtonModule, RouterLink],
  template: `
    <section class="message-page">
      <h1>Acesso negado</h1>
      <p>Seu perfil não permite acessar esta tela.</p>
      <a mat-flat-button [routerLink]="homeUrl()">Ir para a tela inicial</a>
    </section>
  `,
  styleUrl: './message-page.scss',
})
export class Forbidden {
  protected readonly homeUrl = inject(Session).homeUrl;
}
