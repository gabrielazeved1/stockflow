import { Component, input } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';

// cartão de indicador do painel: as notas abaixo do número chegam por projeção
@Component({
  selector: 'app-kpi-card',
  imports: [MatIconModule],
  template: `
    <section class="kpi" [class.alert]="alert()">
      <span class="icon" aria-hidden="true"><mat-icon>{{ icon() }}</mat-icon></span>
      <div>
        <h2>{{ label() }}</h2>
        <p class="figure">{{ value() }}</p>
        <ng-content />
      </div>
    </section>
  `,
  styleUrl: './kpi-card.scss',
})
export class KpiCard {
  readonly label = input.required<string>();
  readonly value = input.required<string>();
  readonly icon = input.required<string>();
  readonly alert = input(false);
}
