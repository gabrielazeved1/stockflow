import { isFractional, UnitOfMeasure } from './labels';

const MAX_INTEGER_DIGITS = 11;
const QUANTITY_SCALE = 3;
// 11 inteiros e 4 casas somam 15 dígitos, o máximo que o double do javascript guarda sem perda
const MONEY_SCALE = 4;

// milhar com ponto (em grupos de 3) e decimal com vírgula, como se digita no brasil
const PT_BR_DECIMAL = /^(\d{1,3}(?:\.\d{3})+|\d+)(?:,(\d+))?$/;

// devolve a forma canônica (1234.5) que vai para a api, ou null se o texto não for um número válido
export function parseDecimal(input: string): string | null {
  const match = PT_BR_DECIMAL.exec(input.trim());
  if (!match) {
    return null;
  }
  const integer = match[1].replaceAll('.', '').replace(/^0+(?=\d)/, '');
  const fraction = (match[2] ?? '').replace(/0+$/, '');
  return fraction ? `${integer}.${fraction}` : integer;
}

export function fitsUnit(value: string, unit: UnitOfMeasure): boolean {
  return scaleOf(value) <= (isFractional(unit) ? QUANTITY_SCALE : 0);
}

export function fitsQuantity(value: string): boolean {
  return integerDigitsOf(value) <= MAX_INTEGER_DIGITS && scaleOf(value) <= QUANTITY_SCALE;
}

export function fitsMoney(value: string): boolean {
  return integerDigitsOf(value) <= MAX_INTEGER_DIGITS && scaleOf(value) <= MONEY_SCALE;
}

// em milésimos inteiros para a prévia do ajuste nunca sofrer erro de ponto flutuante
export function difference(minuend: string, subtrahend: string): string {
  const thousandths = toThousandths(minuend) - toThousandths(subtrahend);
  const negative = thousandths < 0n;
  const digits = (negative ? -thousandths : thousandths).toString().padStart(QUANTITY_SCALE + 1, '0');
  const integer = digits.slice(0, -QUANTITY_SCALE);
  const fraction = digits.slice(-QUANTITY_SCALE).replace(/0+$/, '');
  const result = fraction ? `${integer}.${fraction}` : integer;
  return negative ? `-${result}` : result;
}

export function toApiNumber(value: string): number {
  return Number(value);
}

// sem separador de milhar, para a pessoa editar o número sem apagar pontos
export function toDecimalInput(value: number | null): string {
  return value === null ? '' : String(value).replace('.', ',');
}

export function formatQuantity(value: number, unit: UnitOfMeasure): string {
  return new Intl.NumberFormat('pt-BR', {
    maximumFractionDigits: isFractional(unit) ? QUANTITY_SCALE : 0,
  }).format(value);
}

// para listas que não trazem a unidade, como o histórico: mostra as casas que o valor tiver, até 3
export function formatQuantityWithoutUnit(value: number, options: { signed?: boolean } = {}): string {
  return new Intl.NumberFormat('pt-BR', {
    maximumFractionDigits: QUANTITY_SCALE,
    signDisplay: options.signed ? 'exceptZero' : 'auto',
  }).format(value);
}

export function formatMoney(value: number): string {
  return new Intl.NumberFormat('pt-BR', {
    style: 'currency',
    currency: 'BRL',
    minimumFractionDigits: 2,
    maximumFractionDigits: MONEY_SCALE,
  }).format(value);
}

function scaleOf(value: string): number {
  const dot = value.indexOf('.');
  return dot < 0 ? 0 : value.length - dot - 1;
}

function integerDigitsOf(value: string): number {
  const dot = value.indexOf('.');
  return (dot < 0 ? value : value.slice(0, dot)).replace('-', '').length;
}

function toThousandths(value: string): bigint {
  const negative = value.startsWith('-');
  const [integer, fraction = ''] = value.replace('-', '').split('.');
  const thousandths = BigInt(integer + fraction.padEnd(QUANTITY_SCALE, '0').slice(0, QUANTITY_SCALE));
  return negative ? -thousandths : thousandths;
}
