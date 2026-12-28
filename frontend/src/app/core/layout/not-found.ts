import { Component, inject } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { RouterLink } from '@angular/router';
import { Session } from '../auth/session';

@Component({
  selector: 'app-not-found',
  imports: [MatButtonModule, RouterLink],
  template: `
    <section class="message-page">
      <h1>Página não encontrada</h1>
      <p>O endereço não corresponde a nenhuma tela do StockFlow.</p>
      <a mat-flat-button [routerLink]="homeUrl()">Ir para a tela inicial</a>
    </section>
  `,
  styleUrl: './message-page.scss',
})
export class NotFound {
  protected readonly homeUrl = inject(Session).homeUrl;
}
