// mesma regra do ValidCnpjValidator no backend, para recusar antes do envio
const LENGTH = 14;
const FIRST_WEIGHTS = [5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2];
const SECOND_WEIGHTS = [6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2];
const PUNCTUATION = /[.\-/\s]/g;

export function isValidCnpj(value: string): boolean {
  const digits = value.replace(PUNCTUATION, '');
  if (!new RegExp(`^\\d{${LENGTH}}$`).test(digits) || /^(\d)\1*$/.test(digits)) {
    return false;
  }
  return verifier(digits, FIRST_WEIGHTS) === Number(digits[12]) && verifier(digits, SECOND_WEIGHTS) === Number(digits[13]);
}

export function cnpjDigits(value: string): string {
  return value.replace(/\D/g, '');
}

export function formatCnpj(digits: string): string {
  const match = /^(\d{2})(\d{3})(\d{3})(\d{4})(\d{2})$/.exec(digits);
  return match ? `${match[1]}.${match[2]}.${match[3]}/${match[4]}-${match[5]}` : digits;
}

function verifier(digits: string, weights: number[]): number {
  const sum = weights.reduce((total, weight, index) => total + Number(digits[index]) * weight, 0);
  const rest = sum % 11;
  return rest < 2 ? 0 : 11 - rest;
}
