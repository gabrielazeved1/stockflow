import { Component, inject, signal } from '@angular/core';
import { AbstractControl, FormControl, FormGroup, ReactiveFormsModule, ValidationErrors, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { Router } from '@angular/router';
import { AuthApi } from '../core/auth/auth-api';
import { announceLogout } from '../core/auth/cross-tab';
import { Session } from '../core/auth/session';
import { problemOf } from '../core/http/problem';
import { PASSWORD_RULE, passwordValidator } from './password';
import { UsersApi } from './users-api';

function sameAsNewPassword(group: AbstractControl): ValidationErrors | null {
  const confirmation = group.get('confirmation');
  const mismatch = !!confirmation?.value && confirmation.value !== group.get('newPassword')?.value;
  return mismatch ? { mismatch: true } : null;
}

@Component({
  selector: 'app-change-password',
  imports: [MatButtonModule, MatFormFieldModule, MatInputModule, ReactiveFormsModule],
  templateUrl: './change-password.html',
  styleUrl: './change-password.scss',
})
export class ChangePassword {
  private readonly usersApi = inject(UsersApi);
  private readonly authApi = inject(AuthApi);
  private readonly session = inject(Session);
  private readonly router = inject(Router);

  protected readonly passwordRule = PASSWORD_RULE;
  protected readonly form = new FormGroup(
    {
      currentPassword: new FormControl('', { nonNullable: true, validators: Validators.required }),
      newPassword: new FormControl('', { nonNullable: true, validators: [Validators.required, passwordValidator()] }),
      confirmation: new FormControl('', { nonNullable: true, validators: Validators.required }),
    },
    { validators: sameAsNewPassword },
  );
  protected readonly sending = signal(false);
  protected readonly failure = signal<string | null>(null);

  protected submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const { currentPassword, newPassword } = this.form.getRawValue();
    this.sending.set(true);
    this.failure.set(null);
    this.usersApi.changeOwnPassword(currentPassword, newPassword).subscribe({
      next: () => this.signOut(),
      error: (error: unknown) => {
        this.sending.set(false);
        this.failure.set(problemOf(error).detail);
      },
    });
  }

  // a troca revoga as renovações no servidor, então a sessão deste e dos outros navegadores acaba aqui
  private signOut(): void {
    this.authApi.logout().subscribe({
      complete: () => this.endSession(),
      error: () => this.endSession(),
    });
  }

  private endSession(): void {
    announceLogout();
    this.session.clear();
    void this.router.navigate(['/login'], { queryParams: { senha: 'alterada' } });
  }
}
