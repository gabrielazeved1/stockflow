import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSelectModule } from '@angular/material/select';
import { MatSnackBar } from '@angular/material/snack-bar';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { map, Observable } from 'rxjs';
import { Session } from '../core/auth/session';
import { Role, roleLabels } from '../core/format/labels';
import { applyServerErrors, isConcurrentModification, problemOf } from '../core/http/problem';
import { PASSWORD_RULE, passwordValidator } from './password';
import { User, UsersApi } from './users-api';

const NOT_BLANK = /\S/;
const ROLES: readonly Role[] = ['ADMIN', 'MANAGER', 'OPERATOR'];

const REQUIRED_MESSAGES: Record<string, string> = {
  name: 'Informe o nome',
  email: 'Informe o e-mail',
  role: 'Escolha o perfil',
  password: 'Informe a senha inicial',
};

@Component({
  selector: 'app-user-form',
  imports: [
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    MatProgressBarModule,
    MatSelectModule,
    ReactiveFormsModule,
    RouterLink,
  ],
  templateUrl: './user-form.html',
  styleUrl: './user-form.scss',
})
export class UserForm {
  private readonly api = inject(UsersApi);
  private readonly session = inject(Session);
  private readonly router = inject(Router);
  private readonly snackBar = inject(MatSnackBar);
  private readonly id = toSignal(
    inject(ActivatedRoute).paramMap.pipe(map((params) => Number(params.get('id')) || null)),
    { requireSync: true },
  );

  protected readonly roles = ROLES;
  protected readonly roleLabels = roleLabels;
  protected readonly form = new FormGroup({
    name: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.pattern(NOT_BLANK), Validators.maxLength(120)],
    }),
    email: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.email, Validators.maxLength(254)],
    }),
    role: new FormControl<Role | null>(null, Validators.required),
    password: new FormControl('', { nonNullable: true, validators: [Validators.required, passwordValidator()] }),
  });

  protected readonly editing = computed(() => this.id() !== null);
  protected readonly editingMyself = computed(() => this.id() !== null && this.id() === this.session.user()?.id);
  private readonly loaded = signal<User | null>(null);
  protected readonly loading = signal(false);
  protected readonly notFound = signal(false);
  protected readonly sending = signal(false);
  protected readonly conflict = signal(false);
  protected readonly failure = signal<string[]>([]);

  constructor() {
    if (this.editing()) {
      // a senha inicial só existe no cadastro, a troca é da própria pessoa
      this.form.controls.password.disable();
    }
    if (this.editingMyself()) {
      // o servidor recusa mudar o próprio perfil
      this.form.controls.role.disable();
    }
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
        this.snackBar.open(this.editing() ? 'Usuário salvo' : 'Usuário cadastrado', 'Fechar', { duration: 4000 });
        void this.router.navigate(['/usuarios']);
      },
      error: (error: unknown) => this.fail(error),
    });
  }

  protected messageOf(path: keyof typeof REQUIRED_MESSAGES): string | null {
    const errors = this.form.get(path)?.errors;
    if (!errors) {
      return null;
    }
    if (errors['server']) {
      return errors['server'] as string;
    }
    if (errors['required'] || errors['pattern']) {
      return REQUIRED_MESSAGES[path];
    }
    if (errors['email']) {
      return 'E-mail inválido';
    }
    if (errors['password']) {
      return PASSWORD_RULE;
    }
    if (errors['maxlength']) {
      return `No máximo ${(errors['maxlength'] as { requiredLength: number }).requiredLength} caracteres`;
    }
    return null;
  }

  private load(id: number): void {
    this.loading.set(true);
    this.api.getUser(id).subscribe({
      next: (user) => {
        this.loading.set(false);
        this.conflict.set(false);
        this.failure.set([]);
        this.loaded.set(user);
        this.form.reset({ name: user.name, email: user.email, role: user.role, password: '' });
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

  private save(): Observable<User> {
    const value = this.form.getRawValue();
    const fields = { name: value.name.trim(), email: value.email.trim(), role: value.role as Role };
    const user = this.loaded();
    return user
      ? this.api.updateUser(user.id, { ...fields, version: user.version })
      : this.api.createUser({ ...fields, password: value.password });
  }

  private fail(error: unknown): void {
    this.sending.set(false);
    const problem = problemOf(error);
    if (isConcurrentModification(problem)) {
      this.conflict.set(true);
      return;
    }
    if (problem.type === '/problems/duplicate-resource') {
      this.form.controls.email.setErrors({ server: 'E-mail já cadastrado' });
      this.form.controls.email.markAsTouched();
      return;
    }
    const unmatched = applyServerErrors(this.form, problem);
    this.failure.set(problem.status === 400 && unmatched.length === 0 ? [] : [problem.detail, ...unmatched]);
  }
}
