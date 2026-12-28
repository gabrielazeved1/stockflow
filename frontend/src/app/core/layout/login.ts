import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { ActivatedRoute, Router } from '@angular/router';
import { map, switchMap } from 'rxjs';
import { AuthApi } from '../auth/auth-api';
import { Session } from '../auth/session';
import { toProblem } from '../http/problem';

@Component({
  selector: 'app-login',
  imports: [MatButtonModule, MatCardModule, MatFormFieldModule, MatInputModule, ReactiveFormsModule],
  templateUrl: './login.html',
  styleUrl: './login.scss',
})
export class Login {
  private readonly authApi = inject(AuthApi);
  private readonly session = inject(Session);
  private readonly router = inject(Router);
  private readonly query = inject(ActivatedRoute).snapshot.queryParamMap;

  protected readonly form = inject(FormBuilder).nonNullable.group({
    email: ['', [Validators.required, Validators.email]],
    password: ['', Validators.required],
  });
  protected readonly sending = signal(false);
  protected readonly failure = signal<string | null>(null);
  protected readonly sessionEnded = this.query.get('sessao') === 'expirada';
  protected readonly passwordChanged = this.query.get('senha') === 'alterada';

  constructor() {
    if (this.session.status() === 'authenticated') {
      void this.router.navigateByUrl(this.session.homeUrl(), { replaceUrl: true });
    }
  }

  protected submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const { email, password } = this.form.getRawValue();
    this.sending.set(true);
    this.failure.set(null);

    this.authApi
      .login(email, password)
      .pipe(
        switchMap(({ accessToken }) => {
          // o token entra antes do perfil para o interceptor autenticar o /users/me
          this.session.updateToken(accessToken);
          return this.authApi.me().pipe(map((user) => ({ accessToken, user })));
        }),
      )
      .subscribe({
        next: ({ accessToken, user }) => {
          this.session.signIn(accessToken, user);
          this.session.rememberReturn(this.query.get('retorno') ?? '');
          const destination = this.session.returnUrl() ?? this.session.homeUrl();
          this.session.forgetReturn();
          void this.router.navigateByUrl(destination);
        },
        error: (error: unknown) => this.fail(error),
      });
  }

  private fail(error: unknown): void {
    this.session.clear();
    this.sending.set(false);
    if (!(error instanceof HttpErrorResponse)) {
      throw error;
    }
    // a mesma mensagem para e-mail desconhecido, senha errada ou usuário desativado
    if (error.status === 401) {
      this.failure.set('Credenciais inválidas.');
      this.form.controls.password.reset();
      return;
    }
    this.failure.set(toProblem(error).detail);
  }
}
