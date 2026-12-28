import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { rxResource, takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSelectModule } from '@angular/material/select';
import { MatSnackBar } from '@angular/material/snack-bar';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { map, Observable } from 'rxjs';
import { decimalErrorMessage, moneyValidator, quantityValidator } from '../core/forms/decimal-validators';
import { parseDecimal, toApiNumber, toDecimalInput } from '../core/format/decimal';
import { UnitOfMeasure, units } from '../core/format/labels';
import { applyServerErrors, isConcurrentModification, Problem, problemOf } from '../core/http/problem';
import { CatalogApi, Product } from './catalog-api';
import { categoryOptions } from './category-options';

const SKU_MAX = 64;
const NAME_MAX = 150;
const DESCRIPTION_MAX = 1000;
// o servidor também aceita espaços nas pontas e os descarta
const SKU_PATTERN = /^\s*[A-Za-z0-9][A-Za-z0-9._-]*\s*$/;
const NOT_BLANK = /\S/;

// a api chama de categoryId o que o formulário guarda em category
const serverFields: Record<string, string> = { categoryId: 'category' };

@Component({
  selector: 'app-product-form',
  imports: [
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    MatProgressBarModule,
    MatSelectModule,
    ReactiveFormsModule,
    RouterLink,
  ],
  templateUrl: './product-form.html',
  styleUrl: './product-form.scss',
})
export class ProductForm {
  private readonly api = inject(CatalogApi);
  private readonly router = inject(Router);
  private readonly snackBar = inject(MatSnackBar);
  private readonly id = toSignal(
    inject(ActivatedRoute).paramMap.pipe(map((params) => Number(params.get('id')) || null)),
    { requireSync: true },
  );

  protected readonly units = units;
  // declarado antes do formulário porque a quantidade mínima valida as casas pela unidade
  private readonly unit = new FormControl<UnitOfMeasure | null>(null, Validators.required);
  protected readonly form = new FormGroup({
    sku: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.pattern(SKU_PATTERN), Validators.maxLength(SKU_MAX)],
    }),
    name: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.pattern(NOT_BLANK), Validators.maxLength(NAME_MAX)],
    }),
    unit: this.unit,
    category: new FormControl<number | null>(null),
    costPrice: new FormControl('', { nonNullable: true, validators: moneyValidator() }),
    salePrice: new FormControl('', { nonNullable: true, validators: moneyValidator() }),
    minQuantity: new FormControl('0', {
      nonNullable: true,
      validators: [Validators.required, quantityValidator(() => this.unit.value, { allowZero: true })],
    }),
    description: new FormControl('', { nonNullable: true, validators: Validators.maxLength(DESCRIPTION_MAX) }),
  });

  protected readonly editing = computed(() => this.id() !== null);
  protected readonly loaded = signal<Product | null>(null);
  protected readonly loading = signal(false);
  protected readonly notFound = signal(false);
  protected readonly sending = signal(false);
  protected readonly changingStatus = signal(false);
  protected readonly conflict = signal(false);
  protected readonly failure = signal<string[]>([]);

  private readonly tree = rxResource({ stream: () => this.api.listCategoryTree() });
  // a categoria atual fica na lista mesmo inativa, para a edição não trocar a categoria sem a pessoa pedir
  protected readonly categories = computed(() => {
    const roots = this.tree.hasValue() ? this.tree.value() : [];
    const active = categoryOptions(roots, { onlyActive: true });
    const current = this.loaded()?.categoryId;
    const kept = categoryOptions(roots, { onlyActive: false }).find(
      (option) => option.id === current && !active.some((candidate) => candidate.id === current),
    );
    return kept ? [...active, kept] : active;
  });

  constructor() {
    this.unit.valueChanges
      .pipe(takeUntilDestroyed())
      .subscribe(() => this.form.controls.minQuantity.updateValueAndValidity());
    const id = this.id();
    if (id !== null) {
      this.form.controls.sku.disable();
      this.form.controls.unit.disable();
      this.load(id);
    }
  }

  protected reload(): void {
    const id = this.id();
    if (id !== null) {
      this.load(id);
    }
  }

  protected submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    this.sending.set(true);
    this.failure.set([]);
    this.conflict.set(false);
    this.save().subscribe({
      next: (product) => {
        this.sending.set(false);
        this.snackBar.open(this.editing() ? 'Produto salvo' : 'Produto cadastrado', 'Fechar', { duration: 4000 });
        void this.router.navigate(['/produtos', product.id]);
      },
      error: (error: unknown) => this.fail(error),
    });
  }

  protected toggleStatus(): void {
    const product = this.loaded();
    if (!product) {
      return;
    }
    this.changingStatus.set(true);
    this.failure.set([]);
    this.api.changeProductStatus(product.id, !product.active).subscribe({
      // só a situação e a versão mudam: o que a pessoa já digitou continua no formulário
      next: (changed) => {
        this.changingStatus.set(false);
        this.loaded.set({ ...product, active: changed.active, version: changed.version });
      },
      error: (error: unknown) => {
        this.changingStatus.set(false);
        this.failure.set([problemOf(error).detail]);
      },
    });
  }

  protected errorOf(name: 'costPrice' | 'salePrice' | 'minQuantity' | 'description' | 'name'): string | null {
    return decimalErrorMessage(this.form.controls[name].errors);
  }

  private load(id: number): void {
    this.loading.set(true);
    this.api.getProduct(id).subscribe({
      next: (product) => {
        this.loading.set(false);
        this.conflict.set(false);
        this.failure.set([]);
        this.loaded.set(product);
        this.fill(product);
      },
      error: (error: unknown) => {
        this.loading.set(false);
        if (error instanceof HttpErrorResponse && error.status === 404) {
          this.notFound.set(true);
        } else {
          this.failure.set([problemOf(error).detail]);
        }
      },
    });
  }

  private fill(product: Product): void {
    this.form.reset({
      sku: product.sku,
      name: product.name,
      unit: product.unit,
      category: product.categoryId,
      costPrice: toDecimalInput(product.costPrice),
      salePrice: toDecimalInput(product.salePrice),
      minQuantity: toDecimalInput(product.minQuantity),
      description: product.description ?? '',
    });
  }

  private save(): Observable<Product> {
    const value = this.form.getRawValue();
    const common = {
      name: value.name.trim(),
      description: value.description.trim() || null,
      categoryId: value.category,
      costPrice: money(value.costPrice),
      salePrice: money(value.salePrice),
      minQuantity: toApiNumber(parseDecimal(value.minQuantity) ?? '0'),
    };
    const product = this.loaded();
    if (product) {
      return this.api.updateProduct(product.id, { ...common, version: product.version });
    }
    return this.api.createProduct({ ...common, sku: value.sku.trim(), unit: value.unit as UnitOfMeasure });
  }

  private fail(error: unknown): void {
    this.sending.set(false);
    const problem = problemOf(error);
    if (isConcurrentModification(problem)) {
      this.conflict.set(true);
      return;
    }
    if (problem.type === '/problems/duplicate-resource') {
      this.form.controls.sku.setErrors({ server: 'SKU já cadastrado' });
      this.form.controls.sku.markAsTouched();
      return;
    }
    const unmatched = applyServerErrors(this.form, withFormFields(problem));
    this.failure.set(problem.status === 400 && unmatched.length === 0 ? [] : [problem.detail, ...unmatched]);
  }
}

function money(text: string): number | null {
  const value = parseDecimal(text);
  return value === null ? null : toApiNumber(value);
}

function withFormFields(problem: Problem): Problem {
  return {
    ...problem,
    errors: problem.errors.map((error) => ({ ...error, field: serverFields[error.field] ?? error.field })),
  };
}
