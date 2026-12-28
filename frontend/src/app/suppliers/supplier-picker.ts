import { ChangeDetectorRef, Component, effect, inject, input, untracked } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { MatAutocompleteModule } from '@angular/material/autocomplete';
import { ErrorStateMatcher } from '@angular/material/core';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { map } from 'rxjs';
import { searchAsYouType } from '../core/forms/search-as-you-type';
import { SuppliersApi } from './suppliers-api';

export interface SupplierPick {
  id: number;
  legalName: string;
}

@Component({
  selector: 'app-supplier-picker',
  imports: [MatAutocompleteModule, MatFormFieldModule, MatInputModule, ReactiveFormsModule],
  template: `
    <mat-form-field appearance="outline" class="field">
      <mat-label>Fornecedor</mat-label>
      <input
        matInput
        name="supplier"
        placeholder="Digite a razão social"
        [formControl]="text"
        [matAutocomplete]="auto"
        [errorStateMatcher]="matcher"
        (blur)="control().markAsTouched()"
      />
      <mat-autocomplete #auto [displayWith]="display">
        @for (option of search().options; track option.id) {
          <mat-option [value]="option">{{ option.legalName }}</mat-option>
        }
        @if (search().failure; as failure) {
          <mat-option disabled>{{ failure }}</mat-option>
        }
      </mat-autocomplete>
      @if (control().hasError('required')) {
        <mat-error>Escolha um fornecedor da lista</mat-error>
      } @else if (control().hasError('server')) {
        <mat-error>{{ control().getError('server') }}</mat-error>
      }
    </mat-form-field>
  `,
  styles: '.field { width: 100%; }',
})
export class SupplierPicker {
  readonly control = input.required<FormControl<SupplierPick | null>>();

  private readonly changes = inject(ChangeDetectorRef);
  private readonly api = inject(SuppliersApi);
  protected readonly text = new FormControl<string | SupplierPick>('', { nonNullable: true });
  protected readonly search = searchAsYouType(this.text, (q) =>
    this.api
      .searchSuppliers({ q, active: true, size: 10 })
      .pipe(map((page) => page.content.map(({ id, legalName }) => ({ id, legalName })))),
  );
  protected readonly matcher: ErrorStateMatcher = {
    isErrorState: () => this.control().invalid && this.control().touched,
  };

  constructor() {
    // tocado e erro mudam fora dos sinais, quando o formulário pai é enviado: redesenha para mostrar a mensagem
    effect((onCleanup) => {
      const subscription = this.control().events.subscribe(() => this.changes.markForCheck());
      onCleanup(() => subscription.unsubscribe());
    });

    // texto digitado à mão desfaz a escolha: só vale fornecedor escolhido da lista
    this.text.valueChanges
      .pipe(takeUntilDestroyed())
      .subscribe((value) => this.control().setValue(typeof value === 'string' ? null : value));

    effect(() => {
      const current = this.control().value;
      untracked(() => this.text.setValue(current ?? '', { emitEvent: false }));
    });
  }

  protected readonly display = (value: SupplierPick | string | null): string =>
    typeof value === 'string' ? value : (value?.legalName ?? '');
}
