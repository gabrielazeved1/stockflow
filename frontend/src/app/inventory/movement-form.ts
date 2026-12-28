import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, effect, inject, Signal, signal, untracked } from '@angular/core';
import { rxResource, toSignal } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { MatSnackBar } from '@angular/material/snack-bar';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { ProductPick, ProductPicker } from '../catalog/product-picker';
import {
  decimalErrorMessage,
  moneyValidator,
  quantityValidator,
  trimmedLengthValidator,
} from '../core/forms/decimal-validators';
import { difference, formatQuantity, parseDecimal, toApiNumber } from '../core/format/decimal';
import {
  MovementReason,
  movementReasonLabels,
  MovementType,
  reasonsOf,
  requiresSupplier,
  UnitOfMeasure,
} from '../core/format/labels';
import { applyServerErrors, Problem, toProblem } from '../core/http/problem';
import { SupplierPick, SupplierPicker } from '../suppliers/supplier-picker';
import { InventoryApi, Movement } from './inventory-api';
import { MovementIntent } from './movement-intent';
import { typeOfSlug } from './movement-slug';

const NOTES_MAX = 500;
const JUSTIFICATION_MIN = 10;
const UNKNOWN_OUTCOME = 'Não foi possível confirmar o registro. Tente de novo.';

const titles: Record<MovementType, string> = {
  INBOUND: 'Nova entrada',
  OUTBOUND: 'Nova saída',
  ADJUSTMENT: 'Novo ajuste',
};

// os nomes dos campos na api diferem dos controles que guardam a escolha inteira
const serverFields: Record<string, string> = { productId: 'product', supplierId: 'supplier' };

@Component({
  selector: 'app-movement-form',
  imports: [
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    MatSelectModule,
    ProductPicker,
    ReactiveFormsModule,
    RouterLink,
    SupplierPicker,
  ],
  templateUrl: './movement-form.html',
  styleUrl: './movement-form.scss',
})
export class MovementForm {
  private readonly api = inject(InventoryApi);
  private readonly router = inject(Router);
  private readonly snackBar = inject(MatSnackBar);
  private readonly params = toSignal(inject(ActivatedRoute).queryParamMap, { requireSync: true });

  protected readonly form = new FormGroup({
    product: new FormControl<ProductPick | null>(null, Validators.required),
    reason: new FormControl<MovementReason | null>(null, Validators.required),
    quantity: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, quantityValidator(() => this.unit(), { allowZero: false })],
    }),
    supplier: new FormControl<SupplierPick | null>(null, Validators.required),
    unitCost: new FormControl('', { nonNullable: true, validators: [Validators.required, moneyValidator()] }),
    notes: new FormControl('', { nonNullable: true, validators: Validators.maxLength(NOTES_MAX) }),
    countedQuantity: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, quantityValidator(() => this.unit(), { allowZero: true })],
    }),
    justification: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, trimmedLengthValidator(JUSTIFICATION_MIN, NOTES_MAX)],
    }),
  });

  protected readonly type = computed<MovementType>(() => typeOfSlug(this.params().get('tipo')) ?? 'INBOUND');
  protected readonly title = computed(() => titles[this.type()]);
  protected readonly initialProductId = computed(() => Number(this.params().get('produto')) || null);
  protected readonly reasons = computed(() =>
    reasonsOf(this.type()).map((reason) => ({ value: reason, label: movementReasonLabels[reason] })),
  );

  private readonly product: Signal<ProductPick | null> = toSignal(this.form.controls.product.valueChanges, {
    initialValue: null,
  });
  private readonly reason: Signal<MovementReason | null> = toSignal(this.form.controls.reason.valueChanges, {
    initialValue: null,
  });
  private readonly counted: Signal<string> = toSignal(this.form.controls.countedQuantity.valueChanges, {
    initialValue: '',
  });
  protected readonly unit: Signal<UnitOfMeasure | null> = computed(() => this.product()?.unit ?? null);
  protected readonly needsSupplier = computed(() => {
    const reason = this.reason();
    return this.type() !== 'ADJUSTMENT' && reason !== null && requiresSupplier(reason);
  });
  protected readonly needsUnitCost = computed(() => this.type() === 'INBOUND' && this.reason() === 'PURCHASE');

  protected readonly balance = rxResource({
    params: () => {
      const product = this.product();
      return product && this.type() !== 'INBOUND' ? product.id : undefined;
    },
    stream: ({ params }) => this.api.getBalance(params),
  });
  // prévia em milésimos inteiros, igual à conta do servidor (rn13)
  protected readonly adjustmentDifference = computed(() => {
    const counted = parseDecimal(this.counted());
    if (this.type() !== 'ADJUSTMENT' || counted === null || !this.balance.hasValue()) {
      return null;
    }
    return difference(counted, String(this.balance.value().quantity));
  });

  protected readonly sending = signal(false);
  protected readonly failure = signal<string[]>([]);
  protected readonly result = signal<Movement | null>(null);
  private intent = new MovementIntent();
  private readonly backTo: string | null;

  constructor() {
    this.backTo = this.params().get('origem') === 'estoque' ? this.previousStockUrl() : null;

    effect(() => {
      const type = this.type();
      untracked(() => this.prepareFor(type));
    });

    effect(() => {
      const needsSupplier = this.needsSupplier();
      const needsUnitCost = this.needsUnitCost();
      untracked(() => {
        this.toggle(this.form.controls.supplier, needsSupplier);
        this.toggle(this.form.controls.unitCost, needsUnitCost);
      });
    });

    effect(() => {
      this.unit();
      untracked(() => {
        this.form.controls.quantity.updateValueAndValidity({ emitEvent: false });
        this.form.controls.countedQuantity.updateValueAndValidity({ emitEvent: false });
      });
    });
  }

  protected errorOf(name: keyof typeof this.form.controls): string | null {
    return decimalErrorMessage(this.form.controls[name].errors);
  }

  protected quantity(value: number): string {
    const unit = this.unit();
    const formatted = unit ? formatQuantity(value, unit) : String(value);
    return unit ? `${formatted} ${unit}` : formatted;
  }

  protected signedDifference(value: string): string {
    const unit = this.unit();
    const number = toApiNumber(value);
    const formatted = unit ? formatQuantity(number, unit) : value;
    return number > 0 ? `+${formatted}` : formatted;
  }

  protected submit(): void {
    if (this.form.invalid || this.adjustmentDifference() === '0') {
      this.form.markAllAsTouched();
      return;
    }
    const type = this.type();
    const body = this.bodyFor(type);
    const key = this.intent.send(body);
    this.sending.set(true);
    this.failure.set([]);
    this.result.set(null);

    this.api.record(type, body, key).subscribe({
      next: ({ movement }) => this.succeed(movement),
      error: (error: unknown) => this.fail(error),
    });
  }

  private succeed(movement: Movement): void {
    this.intent.resolve(201);
    this.sending.set(false);
    if (this.backTo) {
      this.snackBar.open(
        `Movimentação registrada. Saldo: ${this.quantity(movement.balanceBefore)} → ${this.quantity(movement.balanceAfter)}`,
        'Fechar',
        { duration: 5000 },
      );
      void this.router.navigateByUrl(this.backTo);
      return;
    }
    this.result.set(movement);
    this.form.controls.quantity.reset();
    this.form.controls.notes.reset();
    this.form.controls.countedQuantity.reset();
    this.form.controls.justification.reset();
    this.balance.reload();
  }

  private fail(error: unknown): void {
    this.sending.set(false);
    if (!(error instanceof HttpErrorResponse)) {
      this.intent.resolve(0);
      throw error;
    }
    this.intent.resolve(error.status);
    if (error.status === 0 || error.status >= 500) {
      this.failure.set([UNKNOWN_OUTCOME]);
      return;
    }
    const problem = toProblem(error);
    const unmatched = applyServerErrors(this.form, withFormFields(problem));
    this.failure.set(problem.status === 400 && unmatched.length === 0 ? [] : [problem.detail, ...unmatched]);
  }

  private bodyFor(type: MovementType): object {
    const value = this.form.getRawValue();
    const productId = value.product?.id;
    if (type === 'ADJUSTMENT') {
      return {
        productId,
        countedQuantity: toApiNumber(parseDecimal(value.countedQuantity) ?? ''),
        justification: value.justification.trim(),
      };
    }
    const notes = value.notes.trim();
    return {
      productId,
      quantity: toApiNumber(parseDecimal(value.quantity) ?? ''),
      reason: value.reason,
      ...(this.needsUnitCost() ? { unitCost: toApiNumber(parseDecimal(value.unitCost) ?? '') } : {}),
      ...(this.needsSupplier() ? { supplierId: value.supplier?.id } : {}),
      ...(notes ? { notes } : {}),
    };
  }

  private prepareFor(type: MovementType): void {
    const adjustment = type === 'ADJUSTMENT';
    const { reason, quantity, notes, countedQuantity, justification } = this.form.controls;
    this.form.reset({ product: this.form.controls.product.value });
    for (const control of [reason, quantity, notes]) {
      this.toggle(control, !adjustment);
    }
    for (const control of [countedQuantity, justification]) {
      this.toggle(control, adjustment);
    }
    this.intent = new MovementIntent();
    this.failure.set([]);
    this.result.set(null);
  }

  private toggle(control: FormControl<unknown>, enabled: boolean): void {
    if (enabled) {
      control.enable({ emitEvent: false });
    } else {
      control.reset();
      control.disable({ emitEvent: false });
    }
  }

  // volta para a lista de estoque como ela estava, com a busca e os filtros
  private previousStockUrl(): string {
    const previous = this.router.currentNavigation()?.previousNavigation?.finalUrl;
    const url = previous ? this.router.serializeUrl(previous) : null;
    return url?.startsWith('/estoque') ? url : '/estoque';
  }
}

function withFormFields(problem: Problem): Problem {
  return {
    ...problem,
    errors: problem.errors.map((error) => ({ ...error, field: serverFields[error.field] ?? error.field })),
  };
}
