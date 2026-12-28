import { AbstractControl, ValidationErrors, ValidatorFn } from '@angular/forms';
import { fitsMoney, fitsQuantity, fitsUnit, parseDecimal } from '../format/decimal';
import { isFractional, UnitOfMeasure } from '../format/labels';

const QUANTITY_DECIMALS = 3;
const MONEY_DECIMALS = 4;

// campo vazio fica para o Validators.required, assim cada tela escolhe a sua mensagem
export function quantityValidator(unitOf: () => UnitOfMeasure | null, options: { allowZero: boolean }): ValidatorFn {
  return (control: AbstractControl<string>): ValidationErrors | null => {
    const text = control.value?.trim();
    if (!text) {
      return null;
    }
    const value = parseDecimal(text);
    if (value === null) {
      return { number: true };
    }
    if (!options.allowZero && value === '0') {
      return { positive: true };
    }
    if (decimalsOf(value) > QUANTITY_DECIMALS) {
      return { decimals: { max: QUANTITY_DECIMALS } };
    }
    if (!fitsQuantity(value)) {
      return { tooLarge: true };
    }
    const unit = unitOf();
    if (unit && !fitsUnit(value, unit)) {
      return isFractional(unit) ? { decimals: { max: QUANTITY_DECIMALS } } : { integerOnly: true };
    }
    return null;
  };
}

export function moneyValidator(): ValidatorFn {
  return (control: AbstractControl<string>): ValidationErrors | null => {
    const text = control.value?.trim();
    if (!text) {
      return null;
    }
    const value = parseDecimal(text);
    if (value === null) {
      return { number: true };
    }
    if (decimalsOf(value) > MONEY_DECIMALS) {
      return { decimals: { max: MONEY_DECIMALS } };
    }
    return fitsMoney(value) ? null : { tooLarge: true };
  };
}

// o servidor também ignora os espaços nas pontas ao contar
export function trimmedLengthValidator(min: number, max: number): ValidatorFn {
  return (control: AbstractControl<string>): ValidationErrors | null => {
    const length = (control.value ?? '').trim().length;
    return length > 0 && (length < min || length > max) ? { trimmedLength: { min, max } } : null;
  };
}

// mensagens das regras comuns, em português; as de campo obrigatório ficam em cada tela
export function decimalErrorMessage(errors: ValidationErrors | null): string | null {
  if (!errors) {
    return null;
  }
  if (errors['server']) {
    return errors['server'] as string;
  }
  if (errors['number']) {
    return 'Número inválido';
  }
  if (errors['positive']) {
    return 'A quantidade deve ser maior que zero';
  }
  if (errors['integerOnly']) {
    return 'Este produto aceita só quantidades inteiras';
  }
  if (errors['decimals']) {
    return `No máximo ${(errors['decimals'] as { max: number }).max} casas decimais`;
  }
  if (errors['tooLarge']) {
    return 'No máximo 11 dígitos antes da vírgula';
  }
  if (errors['maxlength']) {
    return `No máximo ${(errors['maxlength'] as { requiredLength: number }).requiredLength} caracteres`;
  }
  return null;
}

function decimalsOf(value: string): number {
  const dot = value.indexOf('.');
  return dot < 0 ? 0 : value.length - dot - 1;
}
