import { AbstractControl, ValidationErrors, ValidatorFn } from '@angular/forms';

const MIN_CHARACTERS = 10;
// o bcrypt do servidor só lê os primeiros 72 bytes
const MAX_BYTES = 72;

// mesma regra do ValidPassword: caracteres contados como a pessoa vê, bytes em utf-8
export function passwordValidator(): ValidatorFn {
  return (control: AbstractControl<string>): ValidationErrors | null => {
    const value = control.value ?? '';
    if (!value) {
      return null;
    }
    const characters = Array.from(value).length;
    const bytes = new TextEncoder().encode(value).length;
    return characters < MIN_CHARACTERS || bytes > MAX_BYTES ? { password: true } : null;
  };
}

export const PASSWORD_RULE = 'A senha precisa de pelo menos 10 caracteres e no máximo 72 bytes';
