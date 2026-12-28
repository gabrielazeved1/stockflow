import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting, TestRequest } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { LOGOUT_URL } from '../core/auth/auth-api';
import { onLogoutElsewhere } from '../core/auth/cross-tab';
import { Session } from '../core/auth/session';
import { ChangePassword } from './change-password';

const PASSWORD_URL = '/api/v1/users/me/password';

function settle(): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve));
}

describe('ChangePassword', () => {
  let harness: RouterTestingHarness;
  let backend: HttpTestingController;
  let session: Session;
  let element: HTMLElement;

  async function open(): Promise<void> {
    session.signIn('token', {
      id: 7,
      name: 'Ana',
      email: 'ana@stockflow.example',
      role: 'OPERATOR',
      active: true,
      createdAt: '',
    });
    await harness.navigateByUrl('/minha-senha');
    element = harness.routeNativeElement as HTMLElement;
    harness.detectChanges();
  }

  function type(name: string, value: string): void {
    const input = element.querySelector<HTMLInputElement>(`[name="${name}"]`);
    if (!input) {
      throw new Error(`campo ${name} não encontrado`);
    }
    input.value = value;
    input.dispatchEvent(new Event('input'));
    input.dispatchEvent(new Event('blur'));
    harness.detectChanges();
  }

  function saveButton(): HTMLButtonElement {
    const button = Array.from(element.querySelectorAll<HTMLButtonElement>('button')).find(
      (candidate) => candidate.textContent?.trim() === 'Trocar senha',
    );
    if (!button) {
      throw new Error('botão de troca não encontrado');
    }
    return button;
  }

  function fill(current = 'senha-atual-123', next = 'senha-nova-456', confirmation = next): void {
    type('currentPassword', current);
    type('newPassword', next);
    type('confirmation', confirmation);
  }

  function send(): TestRequest {
    saveButton().click();
    harness.detectChanges();
    return backend.expectOne(PASSWORD_URL);
  }

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'minha-senha', component: ChangePassword },
          { path: 'login', children: [] },
        ]),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    });
    harness = await RouterTestingHarness.create();
    backend = TestBed.inject(HttpTestingController);
    session = TestBed.inject(Session);
  });

  afterEach(() => {
    backend.verify();
  });

  it('should ask for the three fields before sending', async () => {
    await open();

    saveButton().click();
    harness.detectChanges();

    const text = element.textContent ?? '';
    expect(text).toContain('Informe a senha atual');
    expect(text).toContain('Informe a nova senha');
    expect(text).toContain('Repita a nova senha');
  });

  it('should apply the password rule to the new password', async () => {
    await open();

    type('newPassword', 'curta');

    expect(element.textContent).toContain('A senha precisa de pelo menos 10 caracteres e no máximo 72 bytes');
  });

  it('should refuse a confirmation different from the new password', async () => {
    await open();

    fill('senha-atual-123', 'senha-nova-456', 'senha-nova-789');
    saveButton().click();
    harness.detectChanges();

    expect(element.textContent).toContain('As senhas não coincidem');
  });

  it('should send the current and the new password with the button disabled meanwhile', async () => {
    await open();
    fill();

    const request = send();

    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({ currentPassword: 'senha-atual-123', newPassword: 'senha-nova-456' });
    expect(saveButton().disabled).toBe(true);
    request.flush(null);
    backend.expectOne(LOGOUT_URL).flush(null);
    await settle();
  });

  it('should show the message of the server when the current password does not match', async () => {
    await open();
    fill();

    send().flush(
      { type: '/problems/business-rule-violation', title: 'Regra', status: 422, detail: 'A senha atual não confere.' },
      { status: 422, statusText: 'Unprocessable Entity' },
    );
    await settle();
    harness.detectChanges();

    expect(element.querySelector('[role="alert"]')?.textContent).toContain('A senha atual não confere.');
    expect(saveButton().disabled).toBe(false);
    expect(session.status()).toBe('authenticated');
  });

  it('should end the session everywhere and send to the login after the change', async () => {
    const otherTab = new Promise<void>((resolve) => {
      const stop = onLogoutElsewhere(() => {
        stop();
        resolve();
      });
    });
    await open();
    fill();

    send().flush(null);
    const logout = backend.expectOne(LOGOUT_URL);
    expect(logout.request.method).toBe('POST');
    logout.flush(null);
    await settle();

    await expect(otherTab).resolves.toBeUndefined();
    expect(session.status()).toBe('anonymous');
    expect(TestBed.inject(Router).url).toBe('/login?senha=alterada');
  });

  it('should still send to the login when the logout fails', async () => {
    await open();
    fill();

    send().flush(null);
    backend.expectOne(LOGOUT_URL).error(new ProgressEvent('error'));
    await settle();

    expect(session.status()).toBe('anonymous');
    expect(TestBed.inject(Router).url).toBe('/login?senha=alterada');
  });
});
