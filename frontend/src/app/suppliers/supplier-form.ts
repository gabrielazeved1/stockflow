import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import {
  AbstractControl,
  FormControl,
  FormGroup,
  ReactiveFormsModule,
  ValidationErrors,
  ValidatorFn,
  Validators,
} from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSelectModule } from '@angular/material/select';
import { MatSnackBar } from '@angular/material/snack-bar';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { map, Observable } from 'rxjs';
import { applyServerErrors, isConcurrentModification, problemOf } from '../core/http/problem';
import { cnpjDigits, formatCnpj, isValidCnpj } from './cnpj';
import { Address, Supplier, SupplierBody, SuppliersApi } from './suppliers-api';

const STATES = [
  'AC', 'AL', 'AP', 'AM', 'BA', 'CE', 'DF', 'ES', 'GO', 'MA', 'MT', 'MS', 'MG', 'PA',
  'PB', 'PR', 'PE', 'PI', 'RJ', 'RN', 'RS', 'RO', 'RR', 'SC', 'SP', 'SE', 'TO',
] as const;
const ZIP_CODE = /^\d{5}-?\d{3}$/;
const NOT_BLANK = /\S/;

function text(max: number, ...validators: ValidatorFn[]): FormControl<string> {
  return new FormControl('', { nonNullable: true, validators: [...validators, Validators.maxLength(max)] });
}

// cnpj é opcional: o campo vazio passa, e o preenchido precisa fechar os dígitos (rn22)
function cnpjValidator(control: AbstractControl<string>): ValidationErrors | null {
  const value = control.value?.trim();
  return value && !isValidCnpj(value) ? { cnpj: true } : null;
}

function optional(value: string): string | null {
  return value.trim() || null;
}

@Component({
  selector: 'app-supplier-form',
  imports: [
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    MatProgressBarModule,
    MatSelectModule,
    ReactiveFormsModule,
    RouterLink,
  ],
  templateUrl: './supplier-form.html',
  styleUrl: './supplier-form.scss',
})
export class SupplierForm {
  private readonly api = inject(SuppliersApi);
  private readonly router = inject(Router);
  private readonly snackBar = inject(MatSnackBar);
  private readonly id = toSignal(
    inject(ActivatedRoute).paramMap.pipe(map((params) => Number(params.get('id')) || null)),
    { requireSync: true },
  );

  protected readonly states = STATES;
  protected readonly form = new FormGroup({
    legalName: text(150, Validators.required, Validators.pattern(NOT_BLANK)),
    contactName: text(120),
    cnpj: new FormControl('', { nonNullable: true, validators: cnpjValidator }),
    email: text(254, Validators.email),
    phone: text(30),
    address: new FormGroup({
      street: text(150),
      number: text(20),
      complement: text(100),
      district: text(100),
      city: text(100),
      state: new FormControl<string | null>(null),
      zipCode: new FormControl('', { nonNullable: true, validators: Validators.pattern(ZIP_CODE) }),
    }),
  });

  protected readonly editing = computed(() => this.id() !== null);
  private readonly loaded = signal<Supplier | null>(null);
  protected readonly loading = signal(false);
  protected readonly notFound = signal(false);
  protected readonly sending = signal(false);
  protected readonly conflict = signal(false);
  protected readonly failure = signal<string[]>([]);

  constructor() {
    this.reload();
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
      next: () => {
        this.sending.set(false);
        this.snackBar.open(this.editing() ? 'Fornecedor salvo' : 'Fornecedor cadastrado', 'Fechar', { duration: 4000 });
        void this.router.navigate(['/fornecedores']);
      },
      error: (error: unknown) => this.fail(error),
    });
  }

  protected messageOf(path: string): string | null {
    const errors = this.form.get(path)?.errors;
    if (!errors) {
      return null;
    }
    if (errors['server']) {
      return errors['server'] as string;
    }
    if (errors['required'] || errors['pattern']) {
      return path === 'legalName' ? 'Informe a razão social' : 'O CEP tem 8 dígitos, com ou sem hífen';
    }
    if (errors['cnpj']) {
      return 'CNPJ inválido';
    }
    if (errors['email']) {
      return 'E-mail inválido';
    }
    if (errors['maxlength']) {
      return `No máximo ${(errors['maxlength'] as { requiredLength: number }).requiredLength} caracteres`;
    }
    return null;
  }

  private load(id: number): void {
    this.loading.set(true);
    this.api.getSupplier(id).subscribe({
      next: (supplier) => {
        this.loading.set(false);
        this.conflict.set(false);
        this.failure.set([]);
        this.loaded.set(supplier);
        this.fill(supplier);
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

  private fill(supplier: Supplier): void {
    const address = supplier.address;
    this.form.reset({
      legalName: supplier.legalName,
      contactName: supplier.contactName ?? '',
      cnpj: supplier.cnpj ? formatCnpj(supplier.cnpj) : '',
      email: supplier.email ?? '',
      phone: supplier.phone ?? '',
      address: {
        street: address?.street ?? '',
        number: address?.number ?? '',
        complement: address?.complement ?? '',
        district: address?.district ?? '',
        city: address?.city ?? '',
        state: address?.state ?? null,
        zipCode: address?.zipCode ?? '',
      },
    });
  }

  private save(): Observable<Supplier> {
    const value = this.form.getRawValue();
    const cnpj = optional(value.cnpj);
    const body: SupplierBody = {
      legalName: value.legalName.trim(),
      contactName: optional(value.contactName),
      cnpj: cnpj ? cnpjDigits(cnpj) : null,
      email: optional(value.email),
      phone: optional(value.phone),
      address: addressOf(value.address),
    };
    const supplier = this.loaded();
    return supplier
      ? this.api.updateSupplier(supplier.id, { ...body, version: supplier.version })
      : this.api.createSupplier(body);
  }

  private fail(error: unknown): void {
    this.sending.set(false);
    const problem = problemOf(error);
    if (isConcurrentModification(problem)) {
      this.conflict.set(true);
      return;
    }
    if (problem.type === '/problems/duplicate-resource') {
      this.form.controls.cnpj.setErrors({ server: 'CNPJ já cadastrado' });
      this.form.controls.cnpj.markAsTouched();
      return;
    }
    const unmatched = applyServerErrors(this.form, problem);
    this.failure.set(problem.status === 400 && unmatched.length === 0 ? [] : [problem.detail, ...unmatched]);
  }
}

// endereço todo em branco vai como ausente, e não como um objeto de campos nulos
function addressOf(value: Record<keyof Address, string | null>): Address | null {
  const address: Address = {
    street: optional(value.street ?? ''),
    number: optional(value.number ?? ''),
    complement: optional(value.complement ?? ''),
    district: optional(value.district ?? ''),
    city: optional(value.city ?? ''),
    state: value.state,
    zipCode: optional(value.zipCode ?? '')?.replace('-', '') ?? null,
  };
  return Object.values(address).some((part) => part !== null) ? address : null;
}
