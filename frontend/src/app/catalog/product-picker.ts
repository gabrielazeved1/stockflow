import { ChangeDetectorRef, Component, effect, inject, input, signal, untracked } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { MatAutocompleteModule } from '@angular/material/autocomplete';
import { ErrorStateMatcher } from '@angular/material/core';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { map } from 'rxjs';
import { searchAsYouType } from '../core/forms/search-as-you-type';
import { UnitOfMeasure } from '../core/format/labels';
import { problemOf } from '../core/http/problem';
import { CatalogApi, Product } from './catalog-api';

export interface ProductPick {
  id: number;
  sku: string;
  name: string;
  unit: UnitOfMeasure;
  active: boolean;
}

@Component({
  selector: 'app-product-picker',
  imports: [MatAutocompleteModule, MatFormFieldModule, MatInputModule, ReactiveFormsModule],
  template: `
    <mat-form-field appearance="outline" class="field">
      <mat-label>{{ label() }}</mat-label>
      <input
        matInput
        name="product"
        placeholder="Digite o nome ou o SKU"
        [formControl]="text"
        [matAutocomplete]="auto"
        [errorStateMatcher]="matcher"
        (blur)="control().markAsTouched()"
      />
      <mat-autocomplete #auto [displayWith]="display">
        @for (option of search().options; track option.id) {
          <mat-option [value]="option">{{ display(option) }}</mat-option>
        }
        @if (search().failure; as failure) {
          <mat-option disabled>{{ failure }}</mat-option>
        }
      </mat-autocomplete>
      @if (loadFailure(); as failure) {
        <mat-error>{{ failure }}</mat-error>
      } @else if (control().hasError('required')) {
        <mat-error>Escolha um produto da lista</mat-error>
      } @else if (control().hasError('server')) {
        <mat-error>{{ control().getError('server') }}</mat-error>
      }
    </mat-form-field>
  `,
  styles: '.field { width: 100%; }',
})
export class ProductPicker {
  readonly control = input.required<FormControl<ProductPick | null>>();
  readonly initialId = input<number | null>(null);
  readonly label = input('Produto');

  private readonly changes = inject(ChangeDetectorRef);
  private readonly api = inject(CatalogApi);
  protected readonly text = new FormControl<string | ProductPick>('', { nonNullable: true });
  protected readonly loadFailure = signal<string | null>(null);
  protected readonly search = searchAsYouType(this.text, (q) =>
    this.api.searchProducts({ q, active: true, size: 10 }).pipe(map((page) => page.content.map(toPick))),
  );
  protected readonly matcher: ErrorStateMatcher = {
    isErrorState: () => this.loadFailure() !== null || (this.control().invalid && this.control().touched),
  };

  constructor() {
    // tocado e erro mudam fora dos sinais, quando o formulário pai é enviado: redesenha para mostrar a mensagem
    effect((onCleanup) => {
      const subscription = this.control().events.subscribe(() => this.changes.markForCheck());
      onCleanup(() => subscription.unsubscribe());
    });

    // texto digitado à mão desfaz a escolha: só vale produto escolhido da lista
    this.text.valueChanges
      .pipe(takeUntilDestroyed())
      .subscribe((value) => this.control().setValue(typeof value === 'string' ? null : value));

    effect(() => {
      const current = this.control().value;
      if (current) {
        untracked(() => this.text.setValue(current, { emitEvent: false }));
      }
    });

    effect(() => {
      const id = this.initialId();
      if (id !== null) {
        untracked(() => this.load(id));
      }
    });
  }

  protected readonly display = (value: ProductPick | string | null): string =>
    typeof value === 'string' ? value : value ? `${value.sku} · ${value.name}` : '';

  private load(id: number): void {
    this.api.getProduct(id).subscribe({
      next: (product) => {
        const pick = toPick(product);
        this.loadFailure.set(null);
        this.text.setValue(pick, { emitEvent: false });
        this.control().setValue(pick);
      },
      error: (error: unknown) => this.loadFailure.set(problemOf(error).detail),
    });
  }
}

function toPick(product: Product): ProductPick {
  return { id: product.id, sku: product.sku, name: product.name, unit: product.unit, active: product.active };
}
